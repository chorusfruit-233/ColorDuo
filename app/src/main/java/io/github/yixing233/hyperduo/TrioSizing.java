/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

/** Pixel sizing shared by SystemUI and the actual-size preview. */
public final class TrioSizing {
    private TrioSizing() {}

    static final class Bounds {
        final float x, y, width, height;
        Bounds(float x, float y, float width, float height) {
            this.x=x; this.y=y; this.width=width; this.height=height;
        }
    }

    private static final TrioAppearance[] BOUNDS_KEYS=new TrioAppearance[4];
    private static final Bounds[] BOUNDS_CACHE=new Bounds[4];
    private static final int[] BOUNDS_FONTS=new int[4];
    private static int nextBounds;

    static synchronized Bounds bounds(TrioAppearance a) {
        // The shared capsule geometry must be selected even when this lookup hits.
        TrioGeometry.setCapsuleLength(a.capsuleLength);
        int font=TrioRenderer.fontGeneration();
        for(int i=0;i<BOUNDS_KEYS.length;i++)
            if(BOUNDS_KEYS[i]==a&&BOUNDS_FONTS[i]==font)return BOUNDS_CACHE[i];
        Bounds result=uncachedBounds(a);
        BOUNDS_KEYS[nextBounds]=a;BOUNDS_FONTS[nextBounds]=font;BOUNDS_CACHE[nextBounds]=result;
        nextBounds=(nextBounds+1)%BOUNDS_KEYS.length;
        return result;
    }
    /** Only a visible outside bolt extends the host. Keep the battery scale unchanged. */
    static Bounds bounds(TrioAppearance a, boolean outside) {
        Bounds box = bounds(a);
        if (!outside || a.boltMode != Prefs.BOLT_OUTSIDE) return box;
        float right = a.outsideEnd();
        return right <= box.x + box.width ? box : new Bounds(box.x, box.y, right - box.x, box.height);
    }

    static synchronized void clearCaches() {
        java.util.Arrays.fill(BOUNDS_KEYS,null);java.util.Arrays.fill(BOUNDS_CACHE,null);nextBounds=0;
    }

    private static Bounds uncachedBounds(TrioAppearance a) {
        Bounds b=baseBounds(a);
        float reserve=a.horizontalReserve(),vertical=a.verticalReserve();
        // Symmetric reserve keeps the original centre fixed as one component moves.
        return reserve==0&&vertical==0?b:new Bounds(b.x-reserve,b.y-vertical,b.width+reserve*2,b.height+vertical*2);
    }

    private static Bounds baseBounds(TrioAppearance a) {
        TrioGeometry.setCapsuleLength(a.capsuleLength);
        final TrioGeometry.SplitRing split = a.ring && (a.splitMode == 1 || a.drawsSimPair() || a.signalIconScale != 100)
                ? TrioGeometry.splitRing(a) : null;
        float capMinX=TrioGeometry.CAP_INK_X, capMaxX=capMinX+TrioGeometry.capInkW();
        float capMinY=TrioGeometry.CAP_INK_TOP, capMaxY=TrioGeometry.CAP_INK_BOTTOM;
        if (a.capsule && a.drawsSimPair()) {
            float radius=4f*a.dotScaleFactor();
            float pitch=a.simStackPitch(radius);
            float rx=(18f*a.pairPitch/100f+radius)*a.signalIconScaleFactor();
            float ry=(pitch/2+radius+(a.pairShape==1?0:Math.abs(a.pairBend)))*a.signalIconScaleFactor();
            for(int z=0;z<3;z++) {
                boolean placed=false;
                for(int part:a.ringZones[z]) if(part==Prefs.PART_SIM_PAIR)placed=true;
                if(!placed)continue;
                float cy=z==0 ? TrioGeometry.capDotTopY()+pitch/2 : z==2
                        ? TrioGeometry.capDotBottomY()-pitch/2
                        : TrioGeometry.capInteriorCy(a.ringStroke*TrioGeometry.CAP_STROKE_RATIO)+a.capsuleRightDy;
                float cx=z==1 ? TrioGeometry.capPairCx(a.ringStroke*TrioGeometry.CAP_STROKE_RATIO,a)
                        +a.capsuleRightDx : TrioGeometry.capDotCx();
                capMinX=Math.min(capMinX,cx+a.pairX-rx);capMaxX=Math.max(capMaxX,cx+a.pairX+rx);
                capMinY=Math.min(capMinY,cy+a.pairY-ry);capMaxY=Math.max(capMaxY,cy+a.pairY+ry);
            }
        }
        if(a.capsule && a.signalDots()) {
            float radius=TrioGeometry.capDotRadius(a);
            float rx=TrioGeometry.capRowHalfWidth(a);
            capMinX=Math.min(capMinX,TrioGeometry.capDotCx()-rx);capMaxX=Math.max(capMaxX,TrioGeometry.capDotCx()+rx);
            capMinY=Math.min(capMinY,TrioGeometry.capDotTopY()-radius);
            capMaxY=Math.max(capMaxY,TrioGeometry.capDotBottomY()+radius);
        }
        if (split != null) return TrioRenderer.includeWifiStandardBounds(a,new Bounds(split.minX, split.minY, split.width(), split.height()));
        if (a.capsule) return TrioRenderer.includeWifiStandardBounds(a,new Bounds(capMinX,capMinY,capMaxX-capMinX,capMaxY-capMinY));
        if (a.rect) return TrioRenderer.includeWifiStandardBounds(a,new Bounds(TrioGeometry.RECT_INK_X,TrioGeometry.RECT_INK_Y,
                TrioGeometry.RECT_INK_W,TrioGeometry.RECT_INK_H));
        return TrioRenderer.includeWifiStandardBounds(a,new Bounds(TrioGeometry.INK_X,TrioGeometry.INK_Y,TrioGeometry.INK_W,TrioGeometry.INK_H));
    }

    public static final class Metrics {
        public final int width, height;
        public final float scale, effectivePercent;
        public final boolean limited;
        Metrics(int width,int height,float scale,float percent,boolean limited) {
            this.width=width;this.height=height;this.scale=scale;
            this.effectivePercent=percent;this.limited=limited;
        }
    }

    /** A larger signal reserves more space instead of reducing the battery's pixel scale. */
    public static Metrics measure(TrioAppearance a,float density,int maxHeight,int maxWidth) {
        return measure(a, density, maxHeight, maxWidth, false);
    }

    static Metrics measure(TrioAppearance a, float density, int maxHeight, int maxWidth, boolean outside) {
        if (a==null || !Float.isFinite(density) || density<=0 || maxHeight<=0 || maxWidth<=0)
            return new Metrics(0,0,0,0,false);
        Bounds b=bounds(a, outside);
        float referenceHeight=a.capsule?TrioGeometry.CAP_INK_H
                :a.rect?TrioGeometry.RECT_INK_H:TrioGeometry.INK_H;
        float base=(a.capsule?15f:20f)*density/referenceHeight;
        float requested=base*a.glyphFit();
        float horizontalPadding=a.capsule?0:4f*density/base;
        float scale=Math.min(requested,Math.min(maxHeight/b.height,maxWidth/(b.width+horizontalPadding)));
        float effective=scale/base;
        // Preserve the old gutter for <=100%; larger drawings reserve their full width.
        float baseWidth=a.capsule?TrioGeometry.capInkW()*base:24f*density;
        float baseHeight=a.capsule?(TrioGeometry.CAP_INK_BOTTOM-TrioGeometry.CAP_INK_TOP)*base:20f*density;
        int width=Math.min(maxWidth,(int)Math.ceil(Math.max(baseWidth,(b.width+horizontalPadding)*scale)-0.001f));
        int height=Math.min(maxHeight,(int)Math.ceil(Math.max(baseHeight,b.height*scale)-0.001f));
        return new Metrics(width,height,scale,effective*100f,scale+0.0001f<requested);
    }

    static boolean transform(int width,int height,TrioAppearance a,float scale,float[] out) {
        return transform(width, height, a, scale, out, false);
    }

    static boolean transform(int width, int height, TrioAppearance a, float scale, float[] out, boolean outside) {
        if(width<=0 || height<=0 || a==null || out==null || out.length<3 || scale<=0) return false;
        Bounds b=bounds(a, outside);
        // A vendor measure pass can temporarily grant less than the requested host size.
        scale=Math.min(scale,Math.min(width/b.width,height/b.height));
        out[0]=scale;
        out[1]=(width-b.width*scale)/2f-b.x*scale;
        out[2]=(height-b.height*scale)/2f-b.y*scale;
        return true;
    }
}
