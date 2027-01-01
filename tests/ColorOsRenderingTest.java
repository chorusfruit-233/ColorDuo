package io.github.yixing233.hyperduo;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Regression scenes for upstream #58/#54 and live clock handoff. Runs production drawing code. */
public final class ColorOsRenderingTest {
    private static int checks;

    private static final class Frame extends Canvas implements AutoCloseable {
        final Graphics2D graphics;
        final List<Float> arcs = new ArrayList<>();
        final List<float[]> ellipseArcs = new ArrayList<>();
        final List<float[]> circles = new ArrayList<>();
        final List<Integer> circleColors = new ArrayList<>();
        final List<Integer> pathColors = new ArrayList<>();
        final List<Path> pathObjects = new ArrayList<>();
        final List<java.awt.geom.Rectangle2D> pathBounds = new ArrayList<>();
        final List<Integer> arcColors = new ArrayList<>();
        final List<Integer> textColors = new ArrayList<>();
        final List<String> texts = new ArrayList<>();
        final List<Float> textSizes = new ArrayList<>();
        final List<Boolean> textBold = new ArrayList<>();
        final List<java.awt.geom.Rectangle2D> textBounds = new ArrayList<>();
        final List<java.awt.geom.Rectangle2D> wifiArcBounds = new ArrayList<>();
        final List<java.awt.Shape> wifiArcInk = new ArrayList<>();
        final List<java.awt.geom.Rectangle2D> wifiDotBounds = new ArrayList<>();
        final List<java.awt.geom.Rectangle2D> outlineBounds = new ArrayList<>();
        final List<Float> textStrokes = new ArrayList<>();
        final List<Float> textUnitScales = new ArrayList<>();
        final List<Integer> bars = new ArrayList<>();
        @Override public void drawRoundRect(RectF rect, float rx, float ry, Paint paint) {
            bars.add(paint.getColor());
            super.drawRoundRect(rect, rx, ry, paint);
        }
        float textSize;

        Frame() { this(new BufferedImage(480, 400, BufferedImage.TYPE_INT_ARGB).createGraphics()); }
        private Frame(Graphics2D graphics) { super(graphics); this.graphics = graphics; }
        @Override public void drawCircle(float x, float y, float radius, Paint paint) {
            java.awt.geom.Point2D point = graphics.getTransform().transform(new java.awt.geom.Point2D.Float(x,y), null);
            java.awt.geom.Point2D size = graphics.getTransform().deltaTransform(new java.awt.geom.Point2D.Float(radius,0), null);
            circles.add(new float[] {(float) point.getX(), (float) point.getY(), (float) Math.hypot(size.getX(),size.getY())});
            circleColors.add(paint.getColor());
            super.drawCircle(x,y,radius,paint);
        }
        @Override public void drawArc(RectF oval, float start, float sweep, boolean center, Paint paint) {
            arcs.add(sweep);
            ellipseArcs.add(new float[]{oval.width(),oval.height(),start,sweep});
            arcColors.add(paint.getColor());
            java.awt.Shape shape = new java.awt.geom.Arc2D.Float(oval.left,oval.top,
                    oval.width(),oval.height(),-start,-sweep,java.awt.geom.Arc2D.OPEN);
            java.awt.Shape strokeInk=graphics.getTransform().createTransformedShape(
                    paint.stroke().createStrokedShape(shape));
            java.awt.geom.Rectangle2D ink=strokeInk.getBounds2D();
            if (Math.abs(((oval.left+oval.right)/2f)-TrioGeometry.W_CX)<0.01f
                    && (Math.abs(((oval.top+oval.bottom)/2f)-TrioGeometry.W1_CY)<0.01f
                        || Math.abs(((oval.top+oval.bottom)/2f)-TrioGeometry.W2_CY)<0.01f)) {
                wifiArcBounds.add(ink);wifiArcInk.add(strokeInk);
            } else outlineBounds.add(ink);
            super.drawArc(oval, start, sweep, center, paint);
        }
        @Override public void drawPath(Path path, Paint paint) {
            pathColors.add(paint.getColor());
            pathObjects.add(path);
            RectF ink=new RectF();path.computeBounds(ink,true);
            java.awt.geom.Rectangle2D bounds = graphics.getTransform().createTransformedShape(
                    new java.awt.geom.Rectangle2D.Float(ink.left,ink.top,ink.width(),ink.height())).getBounds2D();
            pathBounds.add(bounds);
            if (ink.left>51f&&ink.right<68f&&ink.top>69f&&ink.bottom<82f)wifiDotBounds.add(bounds);
            if (paint.getStyle() == Paint.Style.STROKE) outlineBounds.add(bounds);
            super.drawPath(path, paint);
        }
        @Override public void drawText(String text, float x, float y, Paint paint) {
            texts.add(text);
            textSizes.add(paint.getTextSize());
            textBold.add(paint.font().isBold());
            java.awt.geom.Point2D unit=graphics.getTransform().deltaTransform(new java.awt.geom.Point2D.Float(1,0),null);
            textUnitScales.add((float)Math.hypot(unit.getX(),unit.getY()));
            textColors.add(paint.getColor());
            textSize = paint.getTextSize();
            java.awt.geom.Point2D pen = graphics.getTransform().deltaTransform(
                    new java.awt.geom.Point2D.Float(paint.getStrokeWidth(),0),null);
            textStrokes.add((float)Math.hypot(pen.getX(),pen.getY()));
            android.graphics.Rect ink = new android.graphics.Rect();
            paint.getTextBounds(text, 0, text.length(), ink);
            float left = x - (paint.getTextAlign() == Paint.Align.CENTER ? paint.measureText(text) * 0.5f
                    : paint.getTextAlign() == Paint.Align.RIGHT ? paint.measureText(text) : 0f);
            textBounds.add(graphics.getTransform().createTransformedShape(new java.awt.geom.Rectangle2D.Float(
                    left + ink.left, y + ink.top, ink.right - ink.left, ink.bottom - ink.top)).getBounds2D());
            super.drawText(text, x, y, paint);
        }
        @Override public void close() { graphics.dispose(); }
    }

    private static java.awt.geom.Rectangle2D componentBox(Frame f,int part) {
        java.util.List<java.awt.geom.Rectangle2D> boxes=new java.util.ArrayList<>();
        if(part==Prefs.PART_WIFI) {boxes.addAll(f.wifiArcBounds);boxes.addAll(f.wifiDotBounds);}
        else if(part==Prefs.PART_BOLT)boxes.addAll(f.pathBounds);
        else if(part==Prefs.PART_MOBILE||part==Prefs.PART_SIM_1||part==Prefs.PART_SIM_2) {
            for(float[] circle:f.circles)boxes.add(new java.awt.geom.Rectangle2D.Float(circle[0]-circle[2],circle[1]-circle[2],circle[2]*2,circle[2]*2));
        } else boxes.addAll(f.textBounds);
        java.awt.geom.Rectangle2D result=null;
        for(java.awt.geom.Rectangle2D box:boxes) {
            if(result==null)result=(java.awt.geom.Rectangle2D)box.clone();else java.awt.geom.Rectangle2D.union(result,box,result);
        }
        check(result!=null,"fixture paints the selected component "+part);return result;
    }

    private static void componentHorizontalOffsets() throws Exception {
        int[] parts={Prefs.PART_WIFI,Prefs.PART_MOBILE,Prefs.PART_SIM_1,Prefs.PART_SIM_2,Prefs.PART_VALUE,Prefs.PART_BOLT,Prefs.PART_TYPE,Prefs.PART_CLOCK};
        String[] fields={"wifiDx","mobileDx","sim1Dx","sim2Dx","valueDx","boltDx","typeDx","clockDx"};
        TrioState state=new TrioState();state.level=66;state.charging=true;state.wifiLevel=3;state.wifiPresent=true;
        state.mobileLevel=4;state.slotLevels=new int[]{4,2};state.sims=2;state.mobileType="5G";
        for(int i=0;i<parts.length;i++)for(boolean vertical:new boolean[]{false,true})for(int offset:new int[]{-20,20}) {
            TrioSettings base=TrioSettings.defaults();base.enabled=true;base.trioStyle=Prefs.STYLE_RING;base.glyphScale=100;
            base.typeHideOnWifi=false;base.showWifiStandard=false;base.signalMode=Prefs.SIGNAL_IN_RING;
            base.chargingShowsValue=false;base.showSim1=true;base.showSim2=true;
            base.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;state.mobileService=DuoPolicy.Radio.AVAILABLE;
            base.ringZones=Prefs.isSignalRow(parts[i])?new int[][]{new int[]{parts[i]},new int[0],new int[0]}:new int[][]{new int[0],new int[]{parts[i]},new int[0]};
            TrioSettings moved=base.copy();TrioSettings.class.getField(vertical?fields[i].replace("Dx","Dy"):fields[i]).setInt(moved,offset);
            TrioAppearance before=TrioAppearance.of(base),after=TrioAppearance.of(moved);
            TrioSizing.Metrics m0=TrioSizing.measure(before,2f,300,480),m1=TrioSizing.measure(after,2f,300,480);
            try(Frame f0=new Frame();Frame f1=new Frame()) {
                TrioRenderer.drawSizedState(f0,m0.width,m0.height,state,base,m0.scale,false);
                TrioRenderer.drawSizedState(f1,m1.width,m1.height,state,moved,m1.scale,false);
                java.awt.geom.Rectangle2D a=componentBox(f0,parts[i]),b=componentBox(f1,parts[i]);
                float[] t0=new float[3],t1=new float[3];TrioSizing.transform(m0.width,m0.height,before,m0.scale,t0);TrioSizing.transform(m1.width,m1.height,after,m1.scale,t1);
                check(Math.abs((b.getCenterX()-t1[1])/t1[0]-(a.getCenterX()-t0[1])/t0[0]-(vertical?0:offset))<.02,"horizontal position follows its own axis");
                check(Math.abs((b.getCenterY()-t1[2])/t1[0]-(a.getCenterY()-t0[2])/t0[0]-(vertical?offset:0))<.02,"vertical position follows its own axis");
                check(Math.abs(a.getWidth()/t0[0]-b.getWidth()/t1[0])<.02&&Math.abs(a.getHeight()/t0[0]-b.getHeight()/t1[0])<.02,"offset never resizes the component");
            }
        }
    }

    private static void duoTopEditing() {
        TrioSettings base = TrioSettings.defaults();
        base.trioStyle = Prefs.STYLE_RING;
        base.showWifi = base.showSim1 = base.showSim2 = true;
        base.showBolt = false;
        base.mobileTypeMode = Prefs.MOBILE_TYPE_OUT_RING;
        base.signalMode = Prefs.SIGNAL_OUT_RING;
        base.ringZones = Prefs.decodeLayout("1,6|3|9|");
        TrioSettings s = base.copy();
        s.duoMode = true;
        check(TrioAppearance.of(s).ring(90,false,3,"5G",2).parts[0] == Prefs.PART_CLOCK,
                "Duo skips the Wi-Fi duplicate and shows the next top candidate");
        check(TrioZones.withPiece(s,1,TrioZones.Part.BOLT) == s, "Duo protects the centre");
        s = TrioZones.withPiece(s,0,TrioZones.Part.VALUE);
        s = TrioZones.withPiece(s,0,TrioZones.Part.BOLT);
        check(TrioAppearance.of(s).ring(90,true,3,"5G",2).parts[0] == Prefs.PART_BOLT,
                "Duo can place a previously disabled bolt");
        s = TrioZones.moveWithin(s,0,0,1);
        s = TrioSettings.fromBundle(s.toBundle());
        check(TrioAppearance.of(s).ring(90,true,3,"5G",2).parts[0] == Prefs.PART_VALUE,
                "Duo reordering survives transport");
        s = TrioZones.withoutAt(s,0,0);
        s = TrioZones.withPiece(s,0,TrioZones.Part.TYPE);
        check(TrioAppearance.of(s).ring(90,true,-1,"5G",2).parts[0] == Prefs.PART_BOLT,
                "Duo does not show the data type twice");
        s.duoMode = false;
        check(java.util.Arrays.deepEquals(base.ringZones, TrioAppearance.of(s).ringZones)
                && !s.showBolt && s.signalMode == base.signalMode && s.mobileTypeMode == base.mobileTypeMode,
                "leaving Duo restores all original placements and switches");
        s.duoMode = true;
        s = TrioZones.withPiece(s,0,null);
        TrioSettings reload = TrioSettings.fromBundle(s.toBundle(), base);
        check(reload.duoMode && TrioAppearance.of(reload).ringZones[0].length == 0,
                "cleared Duo top stays empty after a live update");
    }

    private static void duoMode() {
        TrioSettings cfg = TrioSettings.defaults();
        cfg.trioStyle = Prefs.STYLE_RING;
        cfg.enabled = cfg.showValue = cfg.showSim1 = cfg.showSim2 = true;
        cfg.ringZones[0] = new int[]{Prefs.PART_VALUE};
        cfg.ringZones[1] = new int[]{Prefs.PART_WIFI};
        cfg.ringZones[2] = new int[]{Prefs.PART_SIM_PAIR};
        check(!TrioAppearance.of(cfg).duoBars, "Duo style inactive by default");
        cfg.duoMode = cfg.duoBars = cfg.chargingShowsValue = true;
        TrioSettings saved = TrioSettings.fromBundle(cfg.toBundle());
        check(saved.duoMode && saved.duoBars, "Duo preferences survive reload");
        check(TrioZones.withoutAt(cfg, 2, 0) == cfg, "Duo protects saved bottom");
        TrioState state = new TrioState();
        state.level = 66;
        state.slotLevels = new int[]{1,3};
        state.dataSlot = 1;
        state.mobileLevel = 3;
        state.sims = 2;
        state.mobileType = "5G";
        state.wifiPresent = true;
        state.wifiLevel = 3;
        try (Frame f = new Frame()) {
            TrioRenderer.drawSizedState(f,240,240,state,cfg,2f,false);
            check(f.bars.isEmpty() && !f.wifiArcBounds.isEmpty() && f.circles.size()==8,
                    "Wi-Fi keeps the original pair");
        }
        state.wifiPresent = false;
        state.charging = true;
        try (Frame f = new Frame()) {
            TrioRenderer.drawSizedState(f,240,240,state,cfg,2f,false);
            check(f.texts.contains("66") && f.texts.contains("5G"), "top and type while charging");
            check(f.bars.size()==4 && f.circles.size()==4 && f.bars.get(2).equals(f.bars.get(0))
                    && !f.bars.get(3).equals(f.bars.get(0))
                    && !f.circleColors.get(1).equals(f.circleColors.get(0)), "SIM 2 bars and SIM 1 dots");
        }
        cfg.dataSimOnly = true;
        state.dataSlot = 0;
        try (Frame f = new Frame()) {
            TrioRenderer.drawSizedState(f,240,240,state,cfg,2f,false);
            check(f.bars.size() == 4 && f.circles.isEmpty() && !f.bars.get(0).equals(f.bars.get(1)),
                    "data-only Duo bars switch to SIM 1 and omit the SIM 2 row");
        }
        cfg.dataSimOnly = false;
        state.dataSlot = 1;
        state.slotLevels[0] = -1;
        state.sims = 1;
        try (Frame f = new Frame()) {
            TrioRenderer.drawSizedState(f,240,240,state,cfg,2f,false);
            check(f.bars.size()==4 && f.circles.isEmpty(), "no phantom secondary SIM");
        }
        cfg.duoBars = false;
        try (Frame f = new Frame()) {
            TrioRenderer.drawSizedState(f,240,240,state,cfg,2f,false);
            check(f.bars.isEmpty() && f.circles.size()==4, "original mobile dots");
        }
        cfg.duoBars = true;
        for (int style : new int[]{Prefs.STYLE_RECT, Prefs.STYLE_CAPSULE}) {
            cfg.trioStyle = style;
            check(!TrioAppearance.of(cfg).duoBars, "non-ring ignores Duo");
        }
    }

    public static void main(String[] args) throws Exception {
        duoMode();
        duoTopEditing();
        componentHorizontalOffsets();
        adaptiveRingOpenings();
        physicalSizing();
        activeNetworkTypePolicy();
        automaticWifiUsesTypePosition();
        wifiStandardBadges();
        wifiStandardReadabilityControls();
        wifiStandardWeightFallback();
        wifiStandardManualOffsets();
        wifiStandardFallbackBounds();
        fullCapsule();
        capsuleSignalClearance();
        clockHandoff();
        readableDefaults();
        largeTextFit();
        percentageSlider();
        ringNumberPolicy();
        memoryRendering();
        independentMemoryText();
        memorySliderRange();
        wifiTypeHandoff();
        pausedGrayscale();
        stackedSimRows();
        flexiblePairRows();
        alignedSplitRows();
        wholeSignalScale();
        trueEllipseRendering();
        centrePairDuringCharging();
        splitDefaultTextClearance();
        capsulePairClockClearance();
        mirroredPairRows();
        System.out.println("Capsule fill, live clock handoff and reachable percentage sizing passed: " + checks + " checks");
    }


    private static final class MarkerSample {
        final double height,coverage,x,top,unit,stroke,symbolHeight;
        MarkerSample(double h,double c,double x,double top,double unit,double stroke,double symbolHeight){height=h;coverage=c;this.x=x;this.top=top;this.unit=unit;this.stroke=stroke;this.symbolHeight=symbolHeight;}
    }

    private static MarkerSample markerSample(int layout,int size,int weight,int zone,boolean paired) {
        return markerSample(layout,size,weight,zone,paired,100);
    }

    private static MarkerSample markerSample(int layout,int size,int weight,int zone,boolean paired,int iconScale) {
        return markerSample(layout,size,weight,zone,paired,iconScale,"6E");
    }

    private static MarkerSample markerSample(int layout,int size,int weight,int zone,boolean paired,int iconScale,
                                              String standard) {
        return markerSample(layout,size,weight,zone,paired,iconScale,standard,0,0);
    }

    private static MarkerSample markerSample(int layout,int size,int weight,int zone,boolean paired,int iconScale,
                                              String standard,int offsetX,int offsetY) {
        TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=300;cfg.wifiScale=iconScale;
        cfg.wifiStandardDx=offsetX;cfg.wifiStandardDy=offsetY;
        cfg.trioStyle=layout==2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;
        cfg.splitMode=layout==1?1:0;cfg.showWifiStandard=true;
        cfg.wifiStandardScale=size;cfg.wifiStandardWeight=weight;
        cfg.typeHideOnWifi=true;cfg.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
        cfg=TrioZones.withPiece(cfg,zone,TrioZones.Part.TYPE);
        if(paired)cfg=TrioZones.withPiece(cfg,TrioZones.Zone.CENTRE.ordinal(),TrioZones.Part.SIM_PAIR);
        TrioState state=new TrioState();state.wifiLevel=3;state.wifiPresent=true;
        state.wifiStandard=standard;state.mobileType="5G";state.slotLevels=new int[]{4,2};state.sims=2;
        TrioSizing.Metrics m=TrioSizing.measure(TrioAppearance.of(cfg),4f,300,480);
        BufferedImage image=new BufferedImage(480,400,BufferedImage.TYPE_INT_ARGB);
        try(Frame frame=new Frame(image.createGraphics())) {
            TrioRenderer.drawSizedState(frame,m.width,m.height,state,cfg,m.scale,false);
            int at=frame.texts.indexOf("6"),suffix=frame.texts.indexOf("E");
            check(at>=0 && (!standard.equals("6E") || suffix==at+1),
                    "size and weight controls retain the complete Wi-Fi standard");
            java.awt.geom.Rectangle2D main=frame.textBounds.get(at);
            for(int i:suffix<0?new int[]{at}:new int[]{at,suffix}) {
                java.awt.geom.Rectangle2D r=frame.textBounds.get(i);
                float pad=frame.textStrokes.get(i)/2f;
                check(r.getMinX()-pad>=-1 && r.getMinY()-pad>=-1
                        && r.getMaxX()+pad<=m.width+1 && r.getMaxY()+pad<=m.height+1,
                        "largest and heaviest standard markers fit the real measured host");
                if(size<=100&&offsetX==0&&offsetY==0) {
                    assertWifiArcClearance(frame,r,pad);
                    for(java.awt.geom.Rectangle2D dot:frame.wifiDotBounds)
                        check(r.getMinX()-pad>dot.getMaxX(),"default anchor clears the Wi-Fi dot");
                }
                if(size<=100&&layout==0&&zone==TrioZones.Zone.CENTRE.ordinal())
                    assertMarkerInsideRing(r,pad,cfg,m);
            }
            if(paired&&size<=100) {
                double pairLeft=Double.POSITIVE_INFINITY;
                for(float[] circle:frame.circles)pairLeft=Math.min(pairLeft,circle[0]-circle[2]);
                check(frame.textBounds.get(suffix).getMaxX()<pairLeft,
                        "left-hand standards stop before a centre SIM pair");
            }
            double coverage=0;
            int left=Math.max(0,(int)Math.floor(main.getMinX())-2),right=Math.min(image.getWidth(),(int)Math.ceil(main.getMaxX())+2);
            int top=Math.max(0,(int)Math.floor(main.getMinY())-2),bottom=Math.min(image.getHeight(),(int)Math.ceil(main.getMaxY())+2);
            for(int y=top;y<bottom;y++)for(int x=left;x<right;x++)coverage+=(image.getRGB(x,y)>>>24)/255.0;
            java.awt.geom.Rectangle2D symbol=null;
            for(java.awt.geom.Rectangle2D ink:frame.wifiArcBounds) {
                if(symbol==null)symbol=(java.awt.geom.Rectangle2D)ink.clone();else java.awt.geom.Rectangle2D.union(symbol,ink,symbol);
            }
            for(java.awt.geom.Rectangle2D ink:frame.wifiDotBounds) {
                if(symbol==null)symbol=(java.awt.geom.Rectangle2D)ink.clone();else java.awt.geom.Rectangle2D.union(symbol,ink,symbol);
            }
            return new MarkerSample(main.getHeight(),coverage,main.getMinX()-symbol.getCenterX(),main.getMinY()-symbol.getCenterY(),frame.textUnitScales.get(at),
                    frame.textStrokes.get(at),symbol.getHeight());
        }
    }

    private static void assertWifiArcClearance(Frame frame,java.awt.geom.Rectangle2D r,float pad) {
        java.awt.geom.Rectangle2D box=new java.awt.geom.Rectangle2D.Double(r.getMinX()-pad,r.getMinY()-pad,
                r.getWidth()+2*pad,r.getHeight()+2*pad);
        for(java.awt.Shape arc:frame.wifiArcInk) {
            java.awt.geom.Area intersection=new java.awt.geom.Area(arc);
            intersection.intersect(new java.awt.geom.Area(box));
            check(intersection.isEmpty(),"shifted standard clears the actual stroked Wi-Fi arcs");
        }
    }

    private static java.util.List<java.awt.geom.Rectangle2D> fixedWifiArcs(TrioSettings cfg,String standard) {
        TrioState state=new TrioState();state.wifiLevel=3;state.wifiPresent=true;state.wifiStandard=standard;
        state.slotLevels=new int[]{4,2};state.sims=2;
        TrioAppearance a=TrioAppearance.of(cfg);
        TrioSizing.Metrics m=TrioSizing.measure(a,4f,300,480);
        java.util.List<java.awt.geom.Rectangle2D> result=new java.util.ArrayList<>();
        try(Frame f=new Frame()) {
            TrioRenderer.drawSizedState(f,m.width,m.height,state,cfg,m.scale,false);
            float[] t=new float[3];check(TrioSizing.transform(m.width,m.height,a,m.scale,t),"host transform resolves");
            for(java.awt.geom.Rectangle2D r:f.wifiArcBounds)
                result.add(new java.awt.geom.Rectangle2D.Double((r.getMinX()-t[1])/t[0],
                        (r.getMinY()-t[2])/t[0],r.getWidth()/t[0],r.getHeight()/t[0]));
            if(standard.isEmpty())check(!f.texts.contains("E"),"unknown standard paints no placeholder");
        }
        return result;
    }

    private static void sameWifiArcs(java.util.List<java.awt.geom.Rectangle2D> expected,
                                     java.util.List<java.awt.geom.Rectangle2D> actual) {
        check(!expected.isEmpty() && expected.size()==actual.size(),"both scenes retain the original Wi-Fi arcs");
        for(int i=0;i<expected.size();i++) {
            java.awt.geom.Rectangle2D a=expected.get(i),b=actual.get(i);
            check(Math.abs(a.getMinX()-b.getMinX())<0.002 && Math.abs(a.getMinY()-b.getMinY())<0.002
                    && Math.abs(a.getWidth()-b.getWidth())<0.002 && Math.abs(a.getHeight()-b.getHeight())<0.002,
                    "standard size and weight never change the arcs' artwork position or scale");
        }
    }

    private static void wifiArcAnchorsStayFixed() {
        for(int layout=0;layout<3;layout++)for(int zone:new int[]{0,1,2}) {
            TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=300;
            cfg.trioStyle=layout==2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;cfg.splitMode=layout==1?1:0;
            cfg.typeHideOnWifi=true;cfg.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
            cfg=TrioZones.withPiece(cfg,zone,TrioZones.Part.TYPE);
            cfg.showWifiStandard=false;
            java.util.List<java.awt.geom.Rectangle2D> baseline=fixedWifiArcs(cfg,"6E");
            cfg.showWifiStandard=true;
            for(int scale:new int[]{50,100,250})for(int weight:new int[]{100,900,1000}) {
                cfg.wifiStandardScale=scale;cfg.wifiStandardWeight=weight;
                sameWifiArcs(baseline,fixedWifiArcs(cfg,"6E"));
            }
            sameWifiArcs(baseline,fixedWifiArcs(cfg,""));
        }
        for(int zone:new int[]{TrioZones.Zone.LEFT.ordinal(),TrioZones.Zone.CENTRE.ordinal()}) {
            TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=300;cfg.trioStyle=Prefs.STYLE_CAPSULE;
            cfg.typeHideOnWifi=true;cfg.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
            cfg=TrioZones.withPiece(cfg,zone,TrioZones.Part.TYPE);
            cfg.showWifiStandard=false;java.util.List<java.awt.geom.Rectangle2D> baseline=fixedWifiArcs(cfg,"6E");
            cfg.showWifiStandard=true;cfg.wifiStandardScale=250;cfg.wifiStandardWeight=1000;
            sameWifiArcs(baseline,fixedWifiArcs(cfg,"6E"));
        }
    }

    private static void wifiOffsetsKeepArcAnchors() {
        for (int shape=0;shape<3;shape++) for (int size:new int[]{50,100,250})
        for (int[] offset:new int[][]{{0,0},{20,-20},{-40,40}}) {
            TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=300;
            cfg.trioStyle=shape==2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;cfg.splitMode=shape==1?1:0;
            cfg.wifiDx=13;cfg.wifiDy=-11;cfg.showWifiStandard=false;
            cfg=TrioZones.withPiece(cfg,1,TrioZones.Part.WIFI);
            java.util.List<java.awt.geom.Rectangle2D> baseline=fixedWifiArcs(cfg,"6E");
            cfg.showWifiStandard=true;cfg.wifiStandardScale=size;
            cfg.wifiStandardDx=offset[0];cfg.wifiStandardDy=offset[1];
            sameWifiArcs(baseline,fixedWifiArcs(cfg,"6E"));
        }
    }

    private static void wifiStandardReadabilityControls() {
        wifiOffsetsKeepArcAnchors();
        for(int layout=0;layout<3;layout++) {
            MarkerSample small=markerSample(layout,50,900,TrioZones.Zone.CENTRE.ordinal(),false);
            MarkerSample normal=markerSample(layout,100,900,TrioZones.Zone.CENTRE.ordinal(),false);
            MarkerSample large=markerSample(layout,250,900,TrioZones.Zone.CENTRE.ordinal(),false);
            System.out.println("Wi-Fi 6E ink height: layout="+layout+" 50%="+small.height
                    +" 100%="+normal.height+" 250%="+large.height);
            check(normal.height/normal.unit>small.height/small.unit+1 && large.height/large.unit>normal.height/normal.unit+5,
                    "large sizes visibly grow beyond the old corner limit in every layout");
            double ratio=(large.height+large.stroke)/large.symbolHeight;
            check(ratio>0.88&&ratio<0.98,"maximum marker is almost the full Wi-Fi symbol height: "+layout+" ratio="+ratio);
            MarkerSample previous=normal;
            for(int setting:new int[]{125,150,200,250}) {
                MarkerSample current=markerSample(layout,setting,900,1,false);
                check(current.height/current.unit>previous.height/previous.unit+0.5,
                        "each larger size range produces real growth instead of being squeezed back");previous=current;
            }
            MarkerSample roomNormal=markerSample(layout,100,900,1,false,100,"6E",-5,-5);
            MarkerSample roomLarge=markerSample(layout,250,900,1,false,100,"6E",-5,-5);
            check(roomLarge.height/roomLarge.unit>roomNormal.height/roomNormal.unit+1,
                    "size above 100 percent grows when the chosen anchor has spare space");

            MarkerSample digitSmall=markerSample(layout,50,900,TrioZones.Zone.CENTRE.ordinal(),false,100,"6");
            MarkerSample digitNormal=markerSample(layout,100,900,TrioZones.Zone.CENTRE.ordinal(),false,100,"6");
            check(digitNormal.height>digitSmall.height*1.4,
                    "ordinary standard numbers retain a visibly larger default size");
            markerSample(layout,250,1000,TrioZones.Zone.CENTRE.ordinal(),false,Prefs.MAX_WIFI_SCALE);
            MarkerSample bold=markerSample(layout,100,700,TrioZones.Zone.CENTRE.ordinal(),false);
            check(normal.coverage>bold.coverage,"weight 900 paints visibly more ink than weight 700");
            for(int zone:new int[]{0,1,2})for(int size:new int[]{50,100,250})for(int weight:new int[]{100,900,1000})
                markerSample(layout,size,weight,zone,false);
        }
        for(int size:new int[]{50,100,250})for(int weight:new int[]{100,900,1000})
            markerSample(2,size,weight,TrioZones.Zone.LEFT.ordinal(),true);
        wifiArcAnchorsStayFixed();
        wifiStandardStaysInsideGlyph();
    }

    private static void wifiStandardWeightFallback() {
        // Model a ROM whose numeric-weight lookup always resolves to the same native face.
        android.graphics.Typeface.ignoreNumericWeights=true;
        try {
            for(int layout=0;layout<3;layout++)for(String standard:new String[]{"6","6E"}) {
                MarkerSample previous=null,light=null;
                for(int weight:new int[]{100,400,700,1000}) {
                    MarkerSample sample=markerSample(layout,50,weight,1,false,100,standard);
                    if(light==null)light=sample;
                    if(previous!=null) {
                        check(Math.abs(sample.height-previous.height)<0.01,
                                "weight adjustment preserves the fitted glyph height");
                        check(sample.coverage>previous.coverage*1.08,
                                "each weight step adds visibly more ink even with one native font face: "+layout+"/"+standard+"/"+weight);
                    }
                    previous=sample;
                }
                check(previous.coverage>light.coverage*1.5,
                        "the full weight range remains visibly adjustable on a fixed-weight ROM");
            }
        } finally {android.graphics.Typeface.ignoreNumericWeights=false;}
    }

    private static void wifiStandardManualOffsets() {
        for(int layout=0;layout<3;layout++)for(String standard:new String[]{"6","6E"}) {
            MarkerSample original=markerSample(layout,50,900,1,false,100,standard,0,0);
            for(int[] offset:new int[][]{{5,-3},{-5,3}}) {
                MarkerSample moved=markerSample(layout,50,900,1,false,100,standard,offset[0],offset[1]);
                check(Math.abs(moved.height-original.height)<0.01,"offset does not resize a marker that already fits");
                check(Math.abs(moved.x-original.x-offset[0]*original.unit)<0.01
                                &&Math.abs(moved.top-original.top-offset[1]*original.unit)<0.01,
                        "both axes follow the exact signed manual displacement");
            }
            MarkerSample reset=markerSample(layout,50,900,1,false,100,standard,0,0);
            check(Math.abs(reset.x-original.x)<0.01&&Math.abs(reset.top-original.top)<0.01,
                    "resetting offsets restores the anchor and invalidates cached geometry");
            TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=300;cfg.showWifiStandard=true;
            cfg.trioStyle=layout==2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;cfg.splitMode=layout==1?1:0;
            cfg.typeHideOnWifi=true;cfg=TrioZones.withPiece(cfg,1,TrioZones.Part.TYPE);
            java.util.List<java.awt.geom.Rectangle2D> arcs=fixedWifiArcs(cfg,standard);
            cfg.wifiStandardDx=20;cfg.wifiStandardDy=-20;sameWifiArcs(arcs,fixedWifiArcs(cfg,standard));
        }
        for(int layout=0;layout<2;layout++) {
            MarkerSample fixed=markerSample(layout,250,900,1,false,100,"6E",0,0);
            MarkerSample chosen=markerSample(layout,250,900,1,false,100,"6E",9,-10);
            check(Math.abs(chosen.height/chosen.unit-fixed.height/fixed.unit)<0.01,
                    "manual offsets do not change the requested maximum glyph size");
        }
    }

    private static void wifiStandardFallbackBounds() {
        for(int layout=0;layout<4;layout++)for(int blocker:new int[]{Prefs.PART_TYPE,Prefs.PART_VALUE}) {
            for(int zone=0;zone<(layout>=2?4:3);zone++) {
                TrioSettings cfg=TrioSettings.defaults();
                cfg.trioStyle=layout>=2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;
                cfg.capsuleCentered=layout==3;
                cfg.splitMode=layout==1?1:0;cfg.glyphScale=300;
                cfg.showWifiStandard=true;cfg.typeHideOnWifi=false;
                cfg.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
                cfg.wifiStandardScale=250;cfg.wifiStandardDx=40;cfg.wifiStandardDy=40;
                cfg.ringZones=new int[Prefs.ZONE_COUNT][];
                for(int z=0;z<cfg.ringZones.length;z++)cfg.ringZones[z]=new int[0];
                cfg.ringZones[zone]=new int[]{blocker,Prefs.PART_WIFI};
                TrioState state=new TrioState();state.level=blocker==Prefs.PART_VALUE?-1:66;
                state.wifiLevel=3;state.wifiPresent=true;state.wifiStandard="6E";
                state.mobileType="";state.mobileService=DuoPolicy.Radio.AVAILABLE;
                TrioSizing.Metrics m=TrioSizing.measure(TrioAppearance.of(cfg),4f,600,1000);
                try(Frame frame=new Frame()) {
                    TrioRenderer.drawSizedState(frame,m.width,m.height,state,cfg,m.scale,false);
                    int at=frame.texts.indexOf("6");
                    check(at>=0,"Wi-Fi fallback draws when a higher-priority reading is unavailable");
                    for(int i=at;i<=at+1;i++) {
                        java.awt.geom.Rectangle2D ink=frame.textBounds.get(i);
                        float pad=frame.textStrokes.get(i)/2f;
                        check(ink.getMinX()-pad>=-1&&ink.getMinY()-pad>=-1
                                        &&ink.getMaxX()+pad<=m.width+1&&ink.getMaxY()+pad<=m.height+1,
                                "fallback marker stays inside the host: layout="+layout+" zone="+zone+" blocker="+blocker);
                    }
                }
            }
        }
    }

    private static void assertMarkerInsideRing(java.awt.geom.Rectangle2D ink,float pad,
                                               TrioSettings cfg,TrioSizing.Metrics m) {
        float[] t=new float[3];check(TrioSizing.transform(m.width,m.height,TrioAppearance.of(cfg),m.scale,t),
                "ring transform resolves for badge clearance");
        double x=ink.getMaxX()+pad-(TrioGeometry.B_CX*t[0]+t[1]);
        double cy=TrioGeometry.B_CY*t[0]+t[2];
        double y=Math.max(Math.abs(ink.getMinY()-pad-cy),Math.abs(ink.getMaxY()+pad-cy));
        double radius=(TrioGeometry.B_R-cfg.ringStroke/2f-1f)*t[0];
        check(x*x+y*y<=radius*radius+0.1,"standard remains inside the battery ring");
    }

    private static void wifiStandardStaysInsideGlyph() {
        for(int layout=0;layout<3;layout++)for(int scale:new int[]{60,100,300})
                for(boolean automatic:new boolean[]{false,true}) {
            TrioSettings cfg=TrioSettings.defaults();cfg.glyphScale=scale;cfg.showWifi=true;
            cfg.trioStyle=layout==2?Prefs.STYLE_CAPSULE:Prefs.STYLE_RING;cfg.splitMode=layout==1?1:0;
            cfg.typeHideOnWifi=automatic;cfg.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
            cfg=TrioZones.withPiece(cfg,TrioZones.Zone.CENTRE.ordinal(),
                    automatic?TrioZones.Part.TYPE:TrioZones.Part.WIFI);
            cfg.showWifiStandard=false;
            TrioSizing.Metrics before=TrioSizing.measure(TrioAppearance.of(cfg),4f,400,600);
            cfg.showWifiStandard=true;
            for(int size:new int[]{50,100,250})for(int weight:new int[]{100,900,1000}) {
                cfg.wifiStandardScale=size;cfg.wifiStandardWeight=weight;
                TrioSizing.Metrics after=TrioSizing.measure(TrioAppearance.of(cfg),4f,400,600);
                if(size<=100)check(before.width==after.width&&before.height==after.height
                                &&Math.abs(before.scale-after.scale)<0.0001f,
                        "small and default markers retain the existing host sizing");
                TrioState state=new TrioState();state.wifiLevel=3;state.wifiPresent=true;
                for(String standard:new String[]{"4","5","6","6E","7"}) {
                    state.wifiStandard=standard;
                    try(Frame f=new Frame()) {
                        TrioRenderer.drawSizedState(f,after.width,after.height,state,cfg,after.scale,false);
                        int at=f.texts.indexOf(standard.equals("6E")?"6":standard);
                        check(at>=0,"all standards remain visible while fitted inside");
                        for(int i=at;i<=at+(standard.equals("6E")?1:0);i++) {
                            java.awt.geom.Rectangle2D ink=f.textBounds.get(i);float pad=f.textStrokes.get(i)/2f;
                            check(ink.getMinX()-pad>=-1&&ink.getMinY()-pad>=-1
                                    &&ink.getMaxX()+pad<=after.width+1&&ink.getMaxY()+pad<=after.height+1,
                                    "every enlarged standard fits the measured host without clipping");
                            if(size<=100) {
                                assertWifiArcClearance(f,ink,pad);
                                if(layout==0)assertMarkerInsideRing(ink,pad,cfg,after);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void wifiStandardBadges() {
        for (int layout = 0; layout < 3; layout++) for (int scale : new int[] {60, 100, 300}) {
            TrioSettings cfg = TrioSettings.defaults();
            cfg.trioStyle = layout == 2 ? Prefs.STYLE_CAPSULE : Prefs.STYLE_RING;
            cfg.splitMode = layout == 1 ? 1 : 0;
            cfg.glyphScale = scale;
            cfg.typeHideOnWifi = true;
            cfg.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
            cfg.showWifi = false; // Automatic Wi-Fi also works with manual Wi-Fi handed back.
            cfg = TrioZones.withPiece(cfg, TrioZones.Zone.CENTRE.ordinal(), TrioZones.Part.TYPE);
            cfg.showWifiStandard = true;
            TrioState state = new TrioState();state.mobileType = "5G";
            state.wifiPresent = true;
            TrioSizing.Metrics size = TrioSizing.measure(TrioAppearance.of(cfg), 1f, 128, 480);
            for (int level : new int[] {0, 2, 4}) for (String standard : new String[] {"4", "5", "6", "6E", "7"}) {
                state.wifiLevel = level;state.wifiStandard = standard;
                try (Frame frame = new Frame()) {
                    TrioRenderer.drawSizedState(frame, size.width, size.height, state, cfg, size.scale, false);
                    boolean sixE = standard.equals("6E");
                    int at = frame.texts.indexOf(sixE ? "6" : standard);
                    check(at >= 0 && (!sixE || frame.texts.indexOf("E") == at + 1),
                            "every supported standard appears in ring, ellipse and capsule");
                    check(!frame.texts.contains("5G"), "automatic Wi-Fi badge replaces the mobile type");
                    for (int i = 0; i < (sixE ? 2 : 1); i++) {
                        java.awt.geom.Rectangle2D ink = frame.textBounds.get(at + i);
                        check(ink.getMinX() >= -1 && ink.getMinY() >= -1
                                && ink.getMaxX() <= size.width + 1 && ink.getMaxY() <= size.height + 1,
                                "standard marker stays inside the measured host at every supported glyph scale");
                    }
                    if (sixE) {
                        java.awt.geom.Rectangle2D digit = frame.textBounds.get(at), suffix = frame.textBounds.get(at + 1);
                        check(suffix.getMinX() >= digit.getMaxX() - 1 && suffix.getMaxY() < digit.getMaxY(),
                                "6E uses an attached, smaller raised suffix without overlapping the main digit");
                    }
                }
            }
            cfg.showWifiStandard = false;state.wifiStandard = "6E";
            try (Frame frame = new Frame()) {
                TrioRenderer.drawSizedState(frame, size.width, size.height, state, cfg, size.scale, false);
                check(!frame.texts.contains("E"), "turning the switch off removes the badge immediately");
            }
            cfg.showWifiStandard = true;state.wifiPresent = false;
            try (Frame frame = new Frame()) {
                TrioRenderer.drawSizedState(frame, size.width, size.height, state, cfg, size.scale, false);
                check(!frame.texts.contains("E") && String.join("",frame.texts).contains("5G"),
                        "default cellular route hides Wi-Fi and its cached badge together");
            }
        }
    }

    private static float renderedOpening(int part,int valueSize,int valueWeight,int boltScale) {
        TrioSettings settings=TrioSettings.defaults();
        settings.trioStyle=Prefs.STYLE_RING;settings.splitMode=0;
        settings.ringZones=Prefs.decodeLayout(part+"|||");
        settings.showValue=settings.showBolt=true;
        settings.chargingShowsValue=false;
        if (part == Prefs.PART_MEMORY) {
            settings.memorySize=valueSize; settings.memoryWeight=valueWeight;
        } else {
            settings.valueEndSize=valueSize; settings.valueWeight=valueWeight;
        }
        settings.boltScale=boltScale;
        TrioState state=new TrioState();state.level=64;
        state.charging=part==Prefs.PART_BOLT;
        try(Frame frame=new Frame()) {
            TrioRenderer.drawState(frame,480,400,state,settings);
            check(frame.arcs.size()>=2,"an occupied top opening draws both track segments");
            return 360f-frame.arcs.get(0)-frame.arcs.get(1);
        }
    }

    private static void adaptiveRingOpenings() {
        String clock=TrioState.sClockText;
        try {
            TrioState.sClockText="19:41";
            float digits=renderedOpening(Prefs.PART_VALUE,36,700,100);
            float time=renderedOpening(Prefs.PART_CLOCK,36,700,100);
            check(digits<time-10f,"issue #10: two battery digits must not reuse the clock's wide opening: digits="+digits+" clock="+time);
            check(renderedOpening(Prefs.PART_VALUE,18,700,100)<digits,"the opening follows a smaller configured percentage font");
            check(renderedOpening(Prefs.PART_VALUE,40,700,100)>=digits,"the opening makes room for a larger percentage font");
            check(renderedOpening(Prefs.PART_VALUE,36,900,100)>=renderedOpening(Prefs.PART_VALUE,36,100,100),
                    "a heavier percentage face cannot leave a narrower opening");
            float bolt=renderedOpening(Prefs.PART_BOLT,36,700,100);
            check(bolt<digits && bolt<time,"the bolt uses its own ink width instead of a text notch");
            float memory=renderedOpening(Prefs.PART_MEMORY,16,700,100);
            check(memory<TrioGeometry.TEXT_GAP_WIDTH_DEG,
                    "the RAM reading measures its own ink instead of the fixed text notch: "+memory);
            check(renderedOpening(Prefs.PART_MEMORY,36,700,100)>memory,
                    "the RAM opening grows with its own font size");
            check(renderedOpening(Prefs.PART_BOLT,36,700,60)<bolt
                    && renderedOpening(Prefs.PART_BOLT,36,700,160)>bolt,"bolt scale immediately changes the arc endpoints");
            for(int zone:new int[]{0,2}) for(int part:new int[]{Prefs.PART_VALUE,Prefs.PART_BOLT,Prefs.PART_CLOCK,Prefs.PART_TYPE})
            for(int stroke:new int[]{4,14,16}) for(int weight:new int[]{100,700,900}) for(int level:new int[]{8,64,100}) {
                TrioSettings settings=TrioSettings.defaults();settings.splitMode=0;settings.ringStroke=stroke;
                settings.ringZones=Prefs.decodeLayout("|||");settings.ringZones[zone]=new int[]{part};
                settings.showValue=settings.showBolt=true;settings.chargingShowsValue=false;
                settings.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;settings.typeHideOnWifi=false;
                settings.valueWeight=settings.clockWeight=settings.typeWeight=weight;
                settings.valueEndSize=settings.clockSize=settings.typeSize=weight==100?18:weight==700?36:60;
                settings.typeSuffixScale=60;settings.boltScale=weight==100?60:weight==700?100:160;
                TrioState state=new TrioState();state.level=level;state.mobileType="5GA";
                state.charging=part==Prefs.PART_BOLT;
                TrioAppearance a=TrioAppearance.of(settings);
                float[] transform=new float[3];TrioRenderer.designTransform(480,400,a,transform);
                try(Frame frame=new Frame()) {
                    TrioRenderer.drawState(frame,480,400,state,settings);
                    int trackSegments=zone==0?2:1;
                    float track=0,lit=0;
                    for(int n=0;n<frame.arcs.size();n++) { if(n<trackSegments)track+=frame.arcs.get(n);else lit+=frame.arcs.get(n); }
                    check(track>0 && Math.abs(lit/track-level/100f)<.0001,"percentage fill is measured over the newly visible arc length");
                    java.awt.geom.Rectangle2D ink=null;
                    for(var box:part==Prefs.PART_BOLT?frame.pathBounds:frame.textBounds)
                        ink=ink==null?box:ink.createUnion(box);
                    check(ink!=null,"the selected opening component actually paints ink");
                    float first=frame.ellipseArcs.get(0)[2];
                    float end=first+frame.ellipseArcs.get(0)[3];
                    double closest=Double.POSITIVE_INFINITY;
                    for(float angle:zone==0?new float[]{end,frame.ellipseArcs.get(1)[2]}:new float[]{first,end}) {
                        double x=(TrioGeometry.B_CX+TrioGeometry.B_R*Math.cos(Math.toRadians(angle)))*transform[0]+transform[1];
                        double y=(TrioGeometry.B_CY+TrioGeometry.B_R*Math.sin(Math.toRadians(angle)))*transform[0]+transform[2];
                        double dx=Math.max(0,Math.max(ink.getMinX()-x,x-ink.getMaxX()));
                        double dy=Math.max(0,Math.max(ink.getMinY()-y,y-ink.getMaxY()));
                        double clearance=Math.hypot(dx,dy)/transform[0]-stroke/2f;
                        check(clearance>=1.9,"arc caps clear actual weighted text/path ink: zone="+zone+" part="+part+" stroke="+stroke+" clearance="+clearance);
                        closest=Math.min(closest,clearance);
                    }
                    if(part==Prefs.PART_VALUE && weight==700 && level==64)
                        check(closest<4,"ordinary percentage digits keep a compact visible clearance");
                    float top=zone==0?360f-track:0f,bottom=zone==2?360f-track:0f;
                    float angle=zone==0?270f+top/2f+2f:90f+bottom/2f+2f;
                    float x=(TrioGeometry.B_CX+TrioGeometry.B_R*(float)Math.cos(Math.toRadians(angle)))*transform[0]+transform[1];
                    float y=(TrioGeometry.B_CY+TrioGeometry.B_R*(float)Math.sin(Math.toRadians(angle)))*transform[0]+transform[2];
                    check(TrioZones.batteryRingAt(transform,a,top,bottom,x,y),"preview hit testing follows the visible arc near its measured endpoint");
                    x=TrioGeometry.B_CX*transform[0]+transform[1];
                    y=(TrioGeometry.B_CY+(zone==0?-TrioGeometry.B_R:TrioGeometry.B_R))*transform[0]+transform[2];
                    check(!TrioZones.batteryRingAt(transform,a,top,bottom,x,y),"the component's open centre remains editable instead of selecting the battery arc");
                }
            }
            TrioSettings signal=TrioSettings.defaults();signal.ringZones=Prefs.decodeLayout("3||7|");
            signal.showSim1=signal.showMobile=true;signal.signalMode=Prefs.SIGNAL_IN_RING;
            TrioState state=new TrioState();state.level=64;state.sims=1;state.slotLevels=new int[]{4,-1};state.mobileLevel=4;
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,signal);
                check(Math.abs((frame.ellipseArcs.get(0)[2]-90f)*2f-96f)<.001,"the opposite signal notch keeps its established bead geometry");
                check(frame.circles.size()==4,"measuring a text opening leaves all four signal beads visible");
            }
        } finally { TrioState.sClockText=clock; }
    }

    private static void splitDefaultTextClearance() {
        TrioSettings settings=TrioSettings.defaults();settings.splitMode=1;
        settings.ringZones=Prefs.decodeLayout("3|||");
        for(int value:new int[]{8,84,100}) {
            TrioState state=new TrioState();state.level=value;
            TrioAppearance appearance=TrioAppearance.of(settings);
            float[] transform=new float[3];TrioRenderer.designTransform(480,400,appearance,transform);
            TrioGeometry.EllipseSide left=new TrioGeometry.EllipseSide(appearance,0);
            TrioGeometry.EllipseSide right=new TrioGeometry.EllipseSide(appearance,1);
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                var ink=frame.textBounds.get(0);
                float start=(left.x(1)+appearance.ringStroke/2f+1)*transform[0]+transform[1];
                float end=(right.x(0)-appearance.ringStroke/2f-1)*transform[0]+transform[1];
                check(ink.getMinX()>=start-.1 && ink.getMaxX()<=end+.1,
                        "default split opening clears battery digits: "+value+" ink="+ink+" gap="+start+":"+end+" font="+frame.textSize);
                check(Math.abs(frame.textSize-Prefs.DEF_VALUE_SIZE)<.05,
                        "default split opening fits the actual default battery font size: value="+value+" actual="+frame.textSize+" ink="+ink+" opening="+TrioGeometry.splitOpeningWidth(appearance,0));
            }
        }
        for(int link:new int[]{0,1})for(int distance:new int[]{10,24})for(int opening:new int[]{16,48}) {
            settings.splitLink=link;settings.splitLeftDistance=distance;settings.splitLeftTop=opening;
            TrioState state=new TrioState();state.level=100;
            TrioAppearance appearance=TrioAppearance.of(settings);float[] transform=new float[3];
            TrioRenderer.designTransform(480,400,appearance,transform);
            var left=new TrioGeometry.EllipseSide(appearance,0);var right=new TrioGeometry.EllipseSide(appearance,1);
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                var ink=frame.textBounds.get(0);
                float from=(left.x(1)+appearance.ringStroke/2f+1)*transform[0]+transform[1];
                float to=(right.x(0)-appearance.ringStroke/2f-1)*transform[0]+transform[1];
                check(ink.getMinX()>=from-.1 && ink.getMaxX()<=to+.1,
                        "narrow split opening fits actual centred glyph overhang: d="+distance+" o="+opening+" ink="+ink+" gap="+from+":"+to+" font="+frame.textSize);
            }
        }
    }

    private static void capsulePairClockClearance() {
        TrioState state=new TrioState();state.level=84;state.slotLevels=new int[]{4,2};
        state.sims=2;state.mobileService=DuoPolicy.Radio.AVAILABLE;TrioState.sClockText="09:41";
        for(int length:new int[]{-30,0,60})for(int size:new int[]{50,100,200}) {
            TrioSettings settings=pairedSettings(Prefs.STYLE_CAPSULE,1,50);
            settings.capsuleLength=length;settings.signalIconScale=size;
            settings.ringZones[TrioZones.Zone.LEFT.ordinal()]=new int[]{Prefs.PART_CLOCK};
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                check(frame.circles.size()==8,"capsule centre keeps both rows beside the clock");
                float pairLeft=Float.MAX_VALUE;
                for(float[] dot:frame.circles)pairLeft=Math.min(pairLeft,dot[0]-dot[2]);
                var clock=frame.textBounds.get(0);
                check(clock.getMaxX()+.1<pairLeft,
                        "capsule centre pair reserves the clock's real ink: length="+length+", size="+size);
            }
        }
    }


    private static void mirroredPairRows() {
        TrioState state=new TrioState();state.level=84;state.mobileService=DuoPolicy.Radio.AVAILABLE;
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE})
        for(int zone:new int[]{0,1,2})for(int[] levels:new int[][]{{4,-1},{-1,2},{4,2}})
        for(int reverse:new int[]{0,1}) {
            state.slotLevels=levels;state.sims=levels[0]>=0&&levels[1]>=0?2:1;
            TrioSettings off=pairedSettings(style,zone,50);off.pairBend=30;off.pairReverse=reverse;
            off.splitMode=style==Prefs.STYLE_RING?1:0;
            TrioSettings on=off.copy();on.pairMirror=1;
            float[] a=new float[3],b=new float[3];
            TrioRenderer.designTransform(480,400,TrioAppearance.of(off),a);
            TrioRenderer.designTransform(480,400,TrioAppearance.of(on),b);
            try(Frame before=new Frame();Frame after=new Frame()) {
                TrioRenderer.drawState(before,480,400,state,off);
                TrioRenderer.drawState(after,480,400,state,on);
                check(before.circles.size()==state.sims*4&&after.circles.size()==state.sims*4,
                        "mirroring never creates a missing SIM row");
                check(before.circleColors.equals(after.circleColors),"mirroring retains each physical SIM's own level");
                for(int row=0;row<state.sims;row++) {
                    float[] p=designDot(before.circles.get(row*4),a),q=designDot(before.circles.get(row*4+1),a);
                    float[] r=designDot(after.circles.get(row*4),b),t=designDot(after.circles.get(row*4+1),b);
                    check(q[1]-p[1]>0&&Math.abs((q[1]-p[1])+(t[1]-r[1]))<.05,
                            "every visible row flips its curvature, including a lone SIM1");
                    check(Math.abs((q[0]-p[0])-(t[0]-r[0]))<.05&&Math.abs(p[2]-r[2])<.05,
                            "mirror changes neither dot pitch nor diameter");
                }
                if(state.sims==2) {
                    float rowPitch=designDot(after.circles.get(4),b)[1]-designDot(after.circles.get(0),b)[1];
                    check((reverse==0?rowPitch:-rowPitch)>0,"mirror keeps the selected SIM order");
                    for(int dot=0;dot<4;dot++) {
                        float[] upper=designDot(after.circles.get(dot),b),lower=designDot(after.circles.get(dot+4),b);
                        check(Math.abs((lower[1]-upper[1])-rowPitch)<.05,"mirrored rows remain parallel rather than crossing");
                        check(Math.abs(rowPitch)+.05>=upper[2]+lower[2],"rows leave room for their actual bead diameter");
                    }
                }
            }
        }
        state.slotLevels=new int[]{4,2};state.sims=2;
        TrioSettings thick=pairedSettings(Prefs.STYLE_RING,1,0);thick.dotScale=200;thick.pairMirror=1;
        float[] transform=new float[3];TrioRenderer.designTransform(480,400,TrioAppearance.of(thick),transform);
        try(Frame frame=new Frame()) {
            TrioRenderer.drawState(frame,480,400,state,thick);
            float[] one=designDot(frame.circles.get(1),transform),two=designDot(frame.circles.get(5),transform);
            check(Math.abs(two[1]-one[1])+.05>=one[2]+two[2],"zero requested gap still prevents thick rows overlapping");
        }
    }

    private static TrioSettings pairedSettings(int style, int zone, int gap) {
        TrioSettings settings = TrioSettings.defaults();
        settings.trioStyle = style;
        settings.showMobile = settings.showSim1 = settings.showSim2 = true;
        settings.signalMode = Prefs.SIGNAL_IN_RING;
        settings.simStackGap = gap;
        settings.ringZones = Prefs.decodeLayout(zone == 0 ? "9|||" : zone == 1 ? "|9||" : "||9|");
        return settings;
    }

    private static void stackedSimRows() {
        TrioState state = new TrioState();
        state.slotLevels = new int[] {4,1};
        state.mobileService = DuoPolicy.Radio.AVAILABLE;
        state.dataSlot = 0;
        for (int style : new int[] {Prefs.STYLE_RING, Prefs.STYLE_CAPSULE}) {
            for (int zone : new int[] {0,2}) {
                float previousPitch = -1;
                for (int gap : new int[] {0,50,150,300}) {
                    TrioSettings settings = pairedSettings(style,zone,gap);
                    try (Frame pair = new Frame(); Frame switched = new Frame(); Frame reference = new Frame()) {
                        TrioRenderer.drawState(pair,480,400,state,settings);
                        check(pair.circles.size()==8,"two physical SIM rows share one opening");
                        for(int i=0;i<4;i++)check(pair.circleColors.get(i)==state.foreground(),"SIM1 full strength stays on top");
                        check(pair.circleColors.get(4)==state.foreground()
                                && pair.circleColors.get(5)!=state.foreground(),"SIM2 has its own strength");
                        float pitch=pair.circles.get(4)[1]-pair.circles.get(0)[1];
                        check(pitch>previousPitch,"each larger gap increases actual row distance");
                        previousPitch=pitch;
                        check(Math.abs(pitch-2f*pair.circles.get(0)[2]*(1f+gap/100f))<0.05f,
                                "gap percentage changes spacing without shrinking dots");
                        state.dataSlot=1;
                        TrioRenderer.drawState(switched,480,400,state,settings);
                        state.dataSlot=0;
                        check(pair.circleColors.equals(switched.circleColors),"data-SIM switch does not exchange physical rows");
                        TrioSettings single=settings.copy();
                        single.ringZones=Prefs.decodeLayout(zone==0 ? "7|||" : "||8|");
                        TrioRenderer.drawState(reference,480,400,state,single);
                        check(reference.circles.size()==4,"independent signals retain four dots");
                        for(int i=0;i<4;i++) {
                            check(Math.abs(pair.circles.get(i)[0]-pair.circles.get(i+4)[0])<.01f,
                                    "rows share horizontal alignment");
                            check(Math.abs(pair.circles.get(i)[2]-pair.circles.get(i+4)[2])<.01f,
                                    "rows share bead diameter");
                        }
                        for(float[] circle:pair.circles)check(circle[0]-circle[2]>=-0.1f && circle[0]+circle[2]<=480.1f
                                && circle[1]-circle[2]>=-0.1f && circle[1]+circle[2]<=400.1f,"maximum spacing remains inside glyph view");
                    }
                }
                for(int[] levels:new int[][] {{4,-1},{-1,2},{-1,-1}}) {
                    state.slotLevels=levels;
                    try(Frame frame=new Frame()) {
                        TrioRenderer.drawState(frame,480,400,state,pairedSettings(style,zone,300));
                        check(frame.circles.size()==(levels[0]<0&&levels[1]<0?0:4),"absent SIM never creates an empty extra row");
                    }
                }
                state.slotLevels=new int[]{4,1};
                for(int enabled=0;enabled<3;enabled++) {
                    TrioSettings toggled=pairedSettings(style,zone,50);
                    toggled.showSim1=enabled==1;toggled.showSim2=enabled==2;
                    try(Frame frame=new Frame()) {
                        TrioRenderer.drawState(frame,480,400,state,toggled);
                        check(frame.circles.size()==(enabled==0?0:4),"paired placement respects each card's visibility switch");
                        check(TrioAppearance.of(toggled).foldsMobile()==(enabled!=0),"disabled paired cards hand native mobile icon back");
                    }
                }
                for(boolean charging:new boolean[]{false,true}) {
                    state.charging=charging;state.wifiPresent=true;state.wifiLevel=3;
                    try(Frame frame=new Frame()) {
                        TrioRenderer.drawState(frame,480,400,state,pairedSettings(style,zone,50));
                        check(frame.circles.size()==8,"Wi-Fi and charging do not silently remove the second SIM row");
                    }
                }
                state.charging=false;
                state.mobileService=DuoPolicy.Radio.REGISTERING;
                try(Frame frame=new Frame()) {
                    TrioRenderer.drawState(frame,480,400,state,pairedSettings(style,zone,50));
                    check(frame.circles.isEmpty(),"registering radio suppresses stale paired readings");
                }
                state.mobileService=DuoPolicy.Radio.AVAILABLE;
            }
        }
    }

    private static void pausedGrayscale() {
        TrioSettings settings = TrioSettings.defaults();
        settings.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        settings.typeHideOnWifi = false;
        settings.ringZones = Prefs.decodeLayout("1|5|7");
        TrioState state = new TrioState();
        state.level = 70;
        state.mobileType = "5G";
        state.useTint = true;
        state.tintColor = 0xff44ccff;
        state.chargingPaused = true;
        settings.pausedGrayAll = false;
        try (Frame ring = new Frame(); Frame all = new Frame()) {
            TrioRenderer.drawState(ring, 480, 400, state, settings);
            settings.pausedGrayAll = true;
            TrioRenderer.drawState(all, 480, 400, state, settings);
            check(ring.arcColors.contains(DuoPolicy.pausedColor(state.tintColor)), "paused battery arc is gray");
            check(ring.textColors.contains(state.tintColor), "ring-only preference retains network text color");
            check(!all.textColors.contains(state.tintColor)
                    && all.textColors.contains(DuoPolicy.pausedColor(state.tintColor)), "all-icons preference grays network text");
        }
        settings.roleColors = true;
        settings.chargingPausedOnDark = 0xff132435;
        settings.chargingPausedOnLight = 0xffeeddaa;
        state.tintColor = 0xffffffff;
        try (Frame ring = new Frame(); Frame all = new Frame()) {
            settings.pausedGrayAll = false;
            TrioRenderer.drawState(ring, 480, 400, state, settings);
            settings.pausedGrayAll = true;
            TrioRenderer.drawState(all, 480, 400, state, settings);
            check(ring.arcColors.contains(settings.chargingPausedOnDark)
                    && ring.textColors.contains(state.tintColor), "custom pause color on ring only");
            check(all.arcColors.contains(settings.chargingPausedOnDark)
                    && all.textColors.contains(settings.chargingPausedOnDark), "pause tint uses original background");
        }
        state.chargingPaused = false;
        state.charging = true;
        try (Frame ring = new Frame(); Frame all = new Frame()) {
            settings.pausedGrayAll = false;
            TrioRenderer.drawState(ring, 480, 400, state, settings);
            settings.pausedGrayAll = true;
            TrioRenderer.drawState(all, 480, 400, state, settings);
            check(ring.arcColors.equals(all.arcColors) && ring.textColors.equals(all.textColors),
                    "grayscale range never changes normal charging");
        }
    }

    private static void wifiTypeHandoff() {
        TrioSettings settings = TrioSettings.defaults();
        settings.trioStyle = Prefs.STYLE_RING;
        settings.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        settings.showWifi = true;
        settings.typeHideOnWifi = true;
        settings.ringZones = Prefs.decodeLayout("|1,5||");
        TrioState state = new TrioState();
        state.level = 70;
        state.mobileType = "5G";
        state.mobileService = DuoPolicy.Radio.AVAILABLE;
        for (boolean connected : new boolean[] {true, false, true, false}) {
            state.wifiPresent = connected;
            state.wifiLevel = connected ? 3 : -1;
            try (Frame frame = new Frame()) {
                TrioRenderer.drawState(frame, 480, 400, state, settings);
                boolean typeDrawn = String.join("", frame.texts).contains("5G");
                check(typeDrawn == !connected, "middle Wi-Fi/RAT priority follows connection: " + connected);
            }
        }
    }

    private static void activeNetworkTypePolicy() {
        for (int style : new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE}) {
            for (boolean ownsWifi : new boolean[]{false,true}) {
                TrioSettings settings=TrioSettings.defaults();settings.trioStyle=style;
                settings.typeHideOnWifi=true;settings.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;
                settings.showWifi=ownsWifi;settings.chargingShowsValue=false;
                settings.ringZones=Prefs.decodeLayout("1|5||");
                TrioState state=new TrioState();state.level=70;state.mobileType="5G";
                state.mobileService=DuoPolicy.Radio.AVAILABLE;
                for(boolean wifiInUse:new boolean[]{true,false,true,false}) {
                    state.wifiPresent=wifiInUse;state.wifiLevel=3;
                    try(Frame frame=new Frame()) {
                        TrioRenderer.drawState(frame,480,400,state,settings);
                        check(String.join("",frame.texts).contains("5G")==!wifiInUse,
                                "active route controls network type even in an otherwise empty cell");
                    }
                    TrioAppearance a=TrioAppearance.of(settings);
                    check(a.visibleMobileType("5G",wifiInUse).equals(wifiInUse?"":"5G"),
                            "outer and inner labels share the same suppression policy");
                }
                settings.typeHideOnWifi=false;
                check(TrioAppearance.of(settings).visibleMobileType("5G",true).equals("5G"),
                        "disabling route following preserves independent mobile type display");
            }
        }
    }

    private static void automaticWifiUsesTypePosition() throws Exception {
        java.lang.reflect.Field field=TrioRenderer.class.getDeclaredField("WIFI_DOT");
        field.setAccessible(true);Path wifiDot=(Path)field.get(null);
        for (int style : new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE}) {
            TrioSettings settings=TrioSettings.defaults();settings.trioStyle=style;
            settings.mobileTypeMode=Prefs.MOBILE_TYPE_IN_RING;settings.typeHideOnWifi=true;
            settings.showWifi=false;settings.chargingShowsValue=false;
            settings.ringZones=Prefs.decodeLayout("|5||");
            int[][] saved=TrioSettings.copyZones(settings.ringZones);
            TrioAppearance a=TrioAppearance.of(settings);
            check(a.ownsWifi(),"automatic inner TYPE takes native Wi-Fi ownership without manual Wi-Fi placement");
            for(boolean wifi:new boolean[]{true,false,true,false}) {
                int[] parts=style==Prefs.STYLE_RING?a.ring(70,false,wifi?3:-1,"5G",2,wifi).parts:
                        a.capsule(70,false,wifi?3:-1,"5G",2,wifi).parts;
                check(parts[TrioZones.Zone.CENTRE.ordinal()]==(wifi?Prefs.PART_WIFI:Prefs.PART_TYPE),
                        "Wi-Fi replaces TYPE in exactly the same cell and restores on mobile data");
                TrioState state=new TrioState();state.level=70;state.mobileType="5G";
                state.wifiPresent=wifi;state.wifiLevel=3;state.mobileService=DuoPolicy.Radio.AVAILABLE;
                try(Frame frame=new Frame()) {
                    TrioRenderer.drawState(frame,480,400,state,settings);
                    check(String.join("",frame.texts).contains("5G")==!wifi,"actual pixels follow the selected route");
                    check(frame.pathObjects.contains(wifiDot)==wifi,"the module itself paints the Wi-Fi symbol at the automatic slot");
                }
            }
            check(java.util.Arrays.deepEquals(saved,settings.ringZones)&&!settings.showWifi,
                    "route changes never mutate persisted layout or manual Wi-Fi preference");
            settings.showWifi=true;settings.ringZones=Prefs.decodeLayout("1|5||");a=TrioAppearance.of(settings);
            int[] parts=style==Prefs.STYLE_RING?a.ring(70,false,3,"5G",2,true).parts:
                    a.capsule(70,false,3,"5G",2,true).parts;
            check(parts[0]!=Prefs.PART_WIFI&&parts[1]==Prefs.PART_WIFI,"explicit Wi-Fi elsewhere cannot duplicate the automatic icon");
            settings.showWifi=false;settings.typeHideOnWifi=false;
            check(!TrioAppearance.of(settings).ownsWifi(),"disabling auto mode returns native Wi-Fi ownership");
        }
    }

    private static void fullCapsule() {
        TrioSettings settings = TrioSettings.defaults();
        settings.trioStyle = Prefs.STYLE_CAPSULE;
        settings.roleColors = false;
        settings.trackAlpha = 0;
        settings.showSim1 = settings.showSim2 = true;
        TrioState state = new TrioState();
        state.slotLevels = new int[]{2, 4};
        // One foreground pass leaves alpha 128. Overlapping rounded pieces leave 192.
        state.useTint = true;
        state.tintColor = 0x80ffffff;
        BufferedImage image = new BufferedImage(880, 320, BufferedImage.TYPE_INT_ARGB);
        try (Frame frame = new Frame(image.createGraphics())) {
            for (boolean bottomDots : new boolean[]{true, false}) {
                settings.ringZones = Prefs.decodeLayout(bottomDots ? "7|3|8|1" : "7|3||1");
                for (int length : new int[]{0, -30, -21, -20, 60}) {
                    settings.capsuleLength = length;
                    for (int width : new int[]{Prefs.DEF_RING_STROKE, Prefs.MIN_RING_STROKE, Prefs.MAX_RING_STROKE}) {
                        settings.ringStroke = width;
                        float[] transform = new float[3];
                        TrioSizing.transform(image.getWidth(), image.getHeight(), TrioAppearance.of(settings), 4f, transform);
                        float stroke = width * TrioGeometry.CAP_STROKE_RATIO;
                        float inset = stroke / 4f;
                        float cx = TrioGeometry.capDotCx(), reach = TrioGeometry.capDotReach(stroke);
                        float leftStart = cx - (bottomDots ? reach : 0);
                        float top = TrioGeometry.CAP_TOP, bottom = TrioGeometry.CAP_BOTTOM;
                        for (int level : new int[]{64, -1, 0, 1, 50, 51, 100}) {
                            state.level = level;
                            TrioRenderer.drawSizedState(frame, image.getWidth(), image.getHeight(), state, settings, 4f, true);
                            int lit = 128;
                            check(capsuleAlpha(image, transform, leftStart + inset, bottom) == (level > 0 ? lit : 0),
                                    "bottom-left round start at " + level + "%, length=" + length);
                            check(capsuleAlpha(image, transform, cx - reach + inset, top) == (level >= 50 ? lit : 0),
                                    "completed left side covers its top round end");
                            check(capsuleAlpha(image, transform, cx + reach - inset, top) == (level > 50 ? lit : 0),
                                    "right side starts with a round tip only above half charge");
                            if (bottomDots) {
                                check(capsuleAlpha(image, transform, cx + reach - inset, bottom) == (level == 100 ? lit : 0),
                                        "bottom-right round end remains track until the fill reaches it");
                            }
                            if (level >= 50) {
                                float tangent = TrioGeometry.CAP_LEFT + TrioGeometry.CAP_RADIUS;
                                // Short capsules trim past the tangent instead of reversing the line.
                                float trim = Math.max(0f, reach - (cx - tangent));
                                float r = TrioGeometry.CAP_RADIUS;
                                float x = tangent - r * (float) Math.sin(trim / r);
                                float dy = r * (1f - (float) Math.cos(trim / r));
                                check(capsuleAlpha(image, transform, bottomDots ? x : tangent,
                                                bottomDots ? bottom - dy : bottom) == lit &&
                                                capsuleAlpha(image, transform, x, top + dy) == lit,
                                        "straight join or trimmed arc endpoint has a single stroke opacity");
                            }
                            if (level == 64 && length == 0 && bottomDots) {
                                // The reported frame ends on the upper-right arc. Sample ahead of
                                // the centerline endpoint, inside its round cap but outside a flat cut.
                                float r = TrioGeometry.CAP_RADIUS, rightTangent = TrioGeometry.capRight() - r;
                                float straight = rightTangent - (cx + reach);
                                double angle = (0.28 * (2 * straight + Math.PI * r) - straight) / r;
                                float x = rightTangent + (float)(r * Math.sin(angle) + inset * Math.cos(angle));
                                float y = top + r + (float)(-r * Math.cos(angle) + inset * Math.sin(angle));
                                check(capsuleAlpha(image, transform, x, y) == lit, "64% has a rounded moving tip");
                            }
                        }
                    }
                }
            }
        }
    }

    private static void capsuleSignalClearance() {
        TrioState state = new TrioState();
        state.level = 100;
        state.sims = 2;
        state.slotLevels = new int[]{2, 4};
        state.mobileService = DuoPolicy.Radio.AVAILABLE;
        state.useTint = true;
        state.tintColor = 0xffffffff;
        TrioSettings s = TrioSettings.defaults();
        s.trioStyle = Prefs.STYLE_CAPSULE;
        s.showMobile = s.showSim1 = s.showSim2 = true;
        s.signalMode = Prefs.SIGNAL_IN_RING;
        s.ringZones = Prefs.decodeLayout("7|3|8|1|10");
        s.capsuleColumns = 3;
        s.ringStroke = Prefs.MAX_RING_STROKE;
        s.trackAlpha = 0;
        for (int length : new int[]{-30, 0, 60}) for (int scale : new int[]{50, 100, 130, 150, 200}) {
            s.capsuleLength = length;
            s.signalIconScale = scale;
            s.dotScale = 110;
            s.sim1Dx = 3;
            s.sim2Dx = -2;
            TrioAppearance a = TrioAppearance.of(s);
            BufferedImage image = new BufferedImage(920, 400, BufferedImage.TYPE_INT_ARGB);
            float[] tr = new float[3];
            TrioSizing.transform(image.getWidth(), image.getHeight(), a, 4f, tr);
            try (Frame frame = new Frame(image.createGraphics())) {
                TrioRenderer.drawSizedState(frame, image.getWidth(), image.getHeight(), state, s, 4f, true);
                check(frame.circles.size() == 8, "two separate rows of four dots");
                for (int row = 0; row < 2; row++) {
                    float[] outer = designDot(frame.circles.get(row == 0 ? 6 : 1), tr);
                    float dir = row == 0 ? 1 : -1;
                    float edge = outer[0] + dir * outer[2];
                    check(capsuleAlpha(image, tr, edge + dir * 2, outer[1]) == 0,
                            "clear border beside enlarged dot, length=" + length + ", scale=" + scale);
                    if (Math.abs(edge - TrioGeometry.capDotCx()) + 10 < TrioGeometry.capOpeningWidth() / 2) {
                        check(capsuleAlpha(image, tr, edge + dir * 7, outer[1]) > 0,
                                "straight line follows reduced and enlarged signal rows");
                    }
                }
                check(capsuleAlpha(image, tr, TrioGeometry.CAP_LEFT, 30.5f) > 0 &&
                        capsuleAlpha(image, tr, TrioGeometry.capRight(), 30.5f) > 0,
                        "both battery caps remain visible");
            }
        }
        s.pairPitch = 140;
        s.pairX = -5;
        s.batteryDx = 3;
        TrioAppearance a = TrioAppearance.of(s);
        float stroke = s.ringStroke * TrioGeometry.CAP_STROKE_RATIO;
        float pairReach = TrioGeometry.capSignalReach(stroke, a, Prefs.PART_SIM_PAIR);
        check(Math.abs(pairReach - ((18 * 1.4f + 4 * 1.1f) * 2 + 8 +
                TrioGeometry.capDotClearance() + stroke / 2)) < .001f, "stacked signal pitch and relative offset");
    }

    private static int capsuleAlpha(BufferedImage image, float[] transform, float x, float y) {
        return image.getRGB(Math.round(transform[1] + x * transform[0]),
                Math.round(transform[2] + y * transform[0])) >>> 24;
    }

    private static void clockHandoff() {
        TrioSettings settings = TrioSettings.defaults();
        settings.trioStyle = Prefs.STYLE_CAPSULE;
        TrioState state = new TrioState();
        TrioState.sClockText = "19:41";
        assertClock(state, settings, true, "untouched capsule keeps its shipped clock");
        settings.ringZones = Prefs.decodeLayout("|3||");
        assertClock(state, settings, false, "empty left with a right-side percentage hands time back");
        settings.ringZones = Prefs.decodeLayout("|||1,6");
        state.wifiPresent = true;
        state.wifiLevel = 3;
        assertClock(state, settings, false, "connected Wi-Fi wins the left slot");
        state.wifiPresent = false;
        assertClock(state, settings, true, "Wi-Fi disconnect resolves the clock fallback");
        state.wifiPresent = true;
        assertClock(state, settings, false, "reconnect restores the native clock");
        settings.ringZones = Prefs.decodeLayout("|||4,6");
        state.charging = true;
        assertClock(state, settings, false, "charging bolt replaces the clock");
        state.charging = false;
        state.chargingPaused = true;
        assertClock(state, settings, false, "paused layout agrees with live painting");
        state.chargingPaused = false;
        assertClock(state, settings, true, "unplugging restores the clock fallback");
        settings.ringZones = Prefs.decodeLayout("|||5,6");
        settings.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        settings.typeHideOnWifi = false;
        state.mobileType = "5G";
        assertClock(state, settings, false, "available network type wins the left slot");
        state.mobileService = DuoPolicy.Radio.REGISTERING;
        assertClock(state, settings, true, "registration clears the type before resolving fallback");
        settings.ringZones = Prefs.decodeLayout("6|||");
        assertClock(state, settings, true, "clock in a capsule opening also owns native time");
        settings.trioStyle = Prefs.STYLE_RING;
        settings.ringZones = Prefs.decodeLayout("|3,6||");
        assertClock(state, settings, false, "clock behind a visible value does not hide native time");
        settings.ringZones = Prefs.decodeLayout("|6||");
        settings.chargingShowsValue = true;
        state.charging = true;
        assertClock(state, settings, false, "charging percentage override releases native time");
        state.charging = false;
        assertClock(state, settings, true, "ring clock resumes after charging");
        TrioState.sClockText = "";
        assertClock(state, settings, false, "missing clock text cannot hide native time");
        TrioState.sClockText = "19:41";
        settings.enabled = false;
        check(!TrioRenderer.drawsClock(state, TrioAppearance.of(settings)), "master off releases the clock");
    }

    private static void assertClock(TrioState state, TrioSettings settings, boolean expected, String scene) {
        try (Frame frame = new Frame()) {
            TrioRenderer.drawState(frame, 480, 400, state, settings);
            boolean painted = frame.texts.contains(TrioState.sClockText) && !TrioState.sClockText.isEmpty();
            check(painted == expected, "scene actually paints the expected clock: " + scene);
            check(TrioRenderer.drawsClock(state, TrioAppearance.of(settings)) == painted,
                    "native clock handoff matches the painted frame: " + scene);
        }
    }

    private static void memorySliderRange() {
        int saved = TrioState.sMemoryPercent;
        try {
            TrioState state = new TrioState();
            state.level = 64;
            state.wifiLevel = 4;
            state.wifiPresent = true;
            TrioSettings s = TrioSettings.defaults();
            s.trioStyle = Prefs.STYLE_CAPSULE;
            s.capsuleColumns = 3;
            s.ringZones = Prefs.decodeLayout("|3||1|10");
            for (int weight : new int[]{100, 700, 900}) {
                s.memoryWeight = weight;
                int previous = 0;
                for (int length : new int[]{Prefs.MIN_CAPSULE_LENGTH, 0, Prefs.MAX_CAPSULE_LENGTH}) {
                    s.capsuleLength = length;
                    int max = TrioRenderer.maxMemorySize(TrioAppearance.of(s));
                    check(max >= previous && max > Prefs.MIN_VALUE_SIZE && max <= Prefs.MAX_CAPSULE_VALUE_SIZE,
                            "memory range follows capsule length: " + length + " max=" + max);
                    if (length == 0) check(max > previous, "extra width increases the available size");
                    previous = max;
                    TrioState.sMemoryPercent = TrioRenderer.PREVIEW_MEMORY_PERCENT;
                    float last = 0;
                    java.awt.geom.Rectangle2D battery = null;
                    for (int n = Prefs.MIN_VALUE_SIZE; n <= max; n++) {
                        s.memorySize = n;
                        try (Frame f = new Frame()) {
                            TrioRenderer.drawState(f, 480, 400, state, s);
                            int m = f.texts.indexOf("68%"), b = f.texts.indexOf("64");
                            check(m >= 0 && b >= 0 && f.textSizes.get(m) > last + 0.1f,
                                    "each offered memory size increases the drawn font up to " + max);
                            last = f.textSizes.get(m);
                            if (battery == null) battery = f.textBounds.get(b);
                            check(battery.equals(f.textBounds.get(b)), "fitting memory preserves the battery frame");
                            check(!battery.intersects(f.textBounds.get(m)), "memory stays in its own column");
                        }
                    }
                    s.memorySize = 50;
                    TrioState.sMemoryPercent = 100;
                    try (Frame f = new Frame()) {
                        TrioRenderer.drawState(f, 480, 400, state, s);
                        check(!battery.intersects(f.textBounds.get(f.texts.indexOf("100%"))),
                                "a wider live reading cannot cover the battery");
                    }
                }
            }
        } finally { TrioState.sMemoryPercent = saved; }
    }

    private static void independentMemoryText() {
        int saved = TrioState.sMemoryPercent;
        try {
            TrioState.sMemoryPercent = 68;
            TrioState state = new TrioState();
            state.level = 88;
            for (int shape = 0; shape < 4; shape++) {
                TrioSettings s = TrioSettings.defaults();
                s.trioStyle = shape < 2 ? Prefs.STYLE_RING : Prefs.STYLE_CAPSULE;
                s.splitMode = shape == 1 ? 1 : 0;
                s.capsuleColumns = shape == 3 ? 3 : 2;
                s.ringZones = Prefs.decodeLayout(shape == 3 ? "|3||1|10" : shape == 2 ? "|3||10" : "10|3||");
                s.valueSize = 24; s.valueWeight = 800;
                s.memorySize = 16; s.memoryWeight = 200;
                float battery, ram;
                try (Frame f = new Frame()) {
                    TrioRenderer.drawState(f, 480, 400, state, s);
                    int m = f.texts.indexOf("68%"), b = f.texts.indexOf("88");
                    check(m >= 0 && b >= 0, "both readings visible " + shape + f.texts);
                    check(!f.textBold.get(m) && f.textBold.get(b), "separate initial weights");
                    battery = f.textSizes.get(b);
                    ram = f.textSizes.get(m);
                }
                s.memorySize = 26; s.memoryWeight = 900;
                try (Frame f = new Frame()) {
                    TrioRenderer.drawState(f, 480, 400, state, s);
                    int m = f.texts.indexOf("68%"), b = f.texts.indexOf("88");
                    check(f.textSizes.get(b) == battery && f.textBold.get(b), "memory edit leaves battery unchanged");
                    check(f.textSizes.get(m) > ram && f.textBold.get(m), "memory edit changes its own ink " + shape);
                    ram = f.textSizes.get(m);
                }
                s.valueSize = 16; s.valueWeight = 100;
                try (Frame f = new Frame()) {
                    TrioRenderer.drawState(f, 480, 400, state, s);
                    int m = f.texts.indexOf("68%"), b = f.texts.indexOf("88");
                    check(f.textSizes.get(m) == ram && f.textBold.get(m), "battery edit leaves memory unchanged");
                    check(f.textSizes.get(b) < battery && !f.textBold.get(b), "battery edit changes its own ink");
                }
            }
        } finally { TrioState.sMemoryPercent = saved; }
    }

    private static void memoryRendering() {
        int saved = TrioState.sMemoryPercent;
        try {
            for (int shape = 0; shape < 3; shape++) for (int zone = 0; zone < (shape == 2 ? 4 : 3); zone++) {
                TrioSettings settings = TrioSettings.defaults();
                settings.trioStyle = shape == 2 ? Prefs.STYLE_CAPSULE : Prefs.STYLE_RING;
                settings.splitMode = shape == 1 ? 1 : 0;
                settings.showValue = false;
                settings.glyphScale = 160;
                settings.ringZones = Prefs.decodeLayout("|||");
                settings.ringZones[zone] = new int[]{Prefs.PART_MEMORY};
                TrioState state = new TrioState();
                state.level = 88;
                TrioSizing.Metrics size = TrioSizing.measure(TrioAppearance.of(settings), 3f, 200, 480);
                for (int percent : new int[]{-1, 0, 68, 100}) {
                    TrioState.sMemoryPercent = percent;
                    try (Frame frame = new Frame()) {
                        TrioRenderer.drawSizedState(frame, size.width, size.height, state, settings, size.scale, false);
                        if (percent < 0) {
                            check(frame.texts.stream().noneMatch(text -> text.endsWith("%")), "unknown RAM draws no placeholder");
                        } else {
                            int index = frame.texts.indexOf(percent + "%");
                            check(index >= 0, "RAM remains visible with battery percentage off: shape=" + shape + " zone=" + zone);
                            java.awt.geom.Rectangle2D ink = frame.textBounds.get(index);
                            check(ink.getMinX() >= -1 && ink.getMinY() >= -1
                                    && ink.getMaxX() <= size.width + 1 && ink.getMaxY() <= size.height + 1,
                                    "RAM text stays inside its host: shape=" + shape + " zone=" + zone);
                        }
                    }
                }
                if (shape == 0 && zone != 1) {
                    TrioState.sMemoryPercent = 100;
                    int maximum = TrioRenderer.maxMemorySize(TrioAppearance.of(settings));
                    check(maximum < Prefs.MAX_RING_VALUE_SIZE, "RAM-only layout removes the inactive font-size range");
                    settings.memorySize = maximum - 1;
                    float before;
                    try (Frame frame = new Frame()) {
                        TrioRenderer.drawState(frame, 480, 400, state, settings);
                        before = frame.textSize;
                    }
                    settings.memorySize = maximum;
                    try (Frame frame = new Frame()) {
                        TrioRenderer.drawState(frame, 480, 400, state, settings);
                        check(frame.textSize > before + 0.1f, "last memory font-size step still enlarges RAM");
                    }
                }
            }
        } finally { TrioState.sMemoryPercent = saved; }
    }

    private static void ringNumberPolicy() {
        TrioSettings s = TrioSettings.defaults();
        s.showWifi = s.showValue = s.lowShowsValue = true;
        s.lowThreshold = 20;
        s.valueSize = 26;
        s.valueEndSize = 19;
        s.roleColors = false;
        TrioState state = new TrioState();
        state.wifiPresent = true;
        state.wifiLevel = 4;
        for (int mode : new int[]{0, 1}) {
            s.splitMode = mode;
            s.ringZones = Prefs.decodeLayout("|1,3||");
            TrioAppearance a = TrioAppearance.of(s);
            for (int level : new int[]{21, 20, 0, -1, 45}) {
                boolean low = level >= 0 && level <= 20;
                int part = a.ring(level, false, 4, "5G", 1, true).parts[1];
                check(part == (low ? Prefs.PART_VALUE : Prefs.PART_WIFI), "threshold and recovery " + level);
                state.level = level;
                try (Frame f = new Frame()) {
                    TrioRenderer.drawState(f, 480, 400, state, s);
                    check(low == f.texts.contains(String.valueOf(level)), "priority and actual ink agree");
                    if (low) check(Math.abs(f.textSize - 26) < .1f, "centre uses its own size");
                }
            }
            check(s.ringZones[1][0] == Prefs.PART_WIFI, "temporary priority keeps the saved layout");
            s.showValue = false;
            check(TrioAppearance.of(s).ring(5,false,4,"",1,true).parts[1] == Prefs.PART_WIFI,
                    "disabled percentage never takes over");
            s.showValue = true;
            state.level = 18;
            for (String layout : new String[]{"3|1||", "|1|3|"}) {
                s.ringZones = Prefs.decodeLayout(layout);
                try (Frame f = new Frame()) {
                    TrioRenderer.drawState(f,480,400,state,s);
                    check(f.texts.size() == 1 && Math.abs(f.textSize - 19) < .1f,
                            "end size independent, no extra centre digit " + layout);
                }
            }
            s.duoMode = true;
            s.ringZones = Prefs.decodeLayout("|1,3||");
            check(TrioAppearance.of(s).ring(5,false,4,"",1,true).parts[1] == Prefs.PART_WIFI,
                    "Duo owns the centre even below the threshold");
            s.duoMode = false;
        }
    }

    private static void percentageSlider() {
        TrioSettings settings = TrioSettings.defaults();
        settings.trioStyle = Prefs.STYLE_RING;
        TrioState state = new TrioState();
        state.level = 88;
        for (int zone : new int[]{0, 2}) for (int stroke : new int[]{4, 14, 16}) {
            settings.ringStroke = stroke;
            settings.ringZones = Prefs.decodeLayout("|||");
            settings.ringZones[zone] = new int[]{Prefs.PART_VALUE};
            int maximum = TrioRenderer.maxValueEndSize(TrioAppearance.of(settings));
            check(maximum >= Prefs.MIN_VALUE_SIZE && maximum < Prefs.MAX_RING_VALUE_SIZE,
                    "opening-specific ceiling removes the inactive slider range");
            settings.valueEndSize = maximum - 1;
            float before;
            try (Frame frame = new Frame()) {
                TrioRenderer.drawState(frame, 480, 400, state, settings);
                before = frame.textSize;
            }
            settings.valueEndSize = maximum;
            try (Frame frame = new Frame()) {
                TrioRenderer.drawState(frame, 480, 400, state, settings);
                check(frame.textSize > before + 0.1f, "last slider step still enlarges the percentage");
            }
        }
        settings.ringZones = Prefs.decodeLayout("|3||");
        check(TrioRenderer.maxValueSize(TrioAppearance.of(settings)) >= Prefs.DEF_VALUE_SIZE,
                "centre range includes the default percentage");
        settings.trioStyle = Prefs.STYLE_CAPSULE;
        check(TrioRenderer.maxValueSize(TrioAppearance.of(settings)) == Prefs.MAX_CAPSULE_VALUE_SIZE,
                "capsule size range is unchanged");
    }

    /** v1.8.0 sizes are requests. Check the final ink, including high-weight three-digit levels. */
    private static void largeTextFit() {
        String clock = TrioState.sClockText;
        TrioSettings s = TrioSettings.defaults();
        TrioState state = new TrioState();
        s.trioStyle = Prefs.STYLE_RING;
        s.duoMode = false;
        s.showValue = true;
        s.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        s.typeHideOnWifi = false;
        s.typeSuffixScale = 100;
        state.wifiPresent = false;
        state.mobileType = "5GA";
        try {
            TrioState.sClockText = "23:59:59";
            for (int stroke : new int[]{4, 14, 16}) for (int weight : new int[]{100, 900}) {
                s.ringStroke = stroke;
                s.valueWeight = s.clockWeight = s.typeWeight = weight;
                s.valueSize = 80;
                s.clockSize = s.typeSize = 64;
                for (String layout : new String[]{"|3||", "|6||", "|5||", "6|3|5|"}) {
                    s.ringZones = Prefs.decodeLayout(layout);
                    for (int level : new int[]{8, 88, 100}) {
                        state.level = level;
                        float[] tr = new float[3];
                        TrioSizing.transform(480, 400, TrioAppearance.of(s), 3f, tr);
                        try (Frame f = new Frame()) {
                            TrioRenderer.drawSizedState(f, 480, 400, state, s, 3f, true, false);
                            String id = layout + " " + weight + " " + stroke + " " + level;
                            check(!f.textBounds.isEmpty(), "missing large reading " + id);
                            if (layout.equals("|3||") && level == 8)
                                check(f.textSize > 56, "single digit grows past the old limit " + id);
                            int centre = layout.startsWith("|") ? 0 : 1;
                            var box = f.textBounds.get(centre);
                            double x = tr[1] + TrioGeometry.B_CX * tr[0];
                            double y = tr[2] + TrioGeometry.B_CY * tr[0];
                            double radius = (TrioGeometry.B_R - stroke * .5) * tr[0];
                            for (double dx : new double[]{box.getMinX() - x, box.getMaxX() - x})
                                for (double dy : new double[]{box.getMinY() - y, box.getMaxY() - y})
                                    check(Math.hypot(dx, dy) < radius, "ink touches circle " + id + " " + box);
                            for (int i = 0; i < f.textBounds.size(); i++) if (i != centre)
                                check(!box.intersects(f.textBounds.get(i)), "neighbour collision " + id);
                        }
                    }
                }
            }
            s.trioStyle = Prefs.STYLE_CAPSULE;
            s.clockSize = s.typeSize = s.valueSize = 80;
            s.ringZones = Prefs.decodeLayout("|3||6|5");
            for (int length : new int[]{-30, 0, 60}) for (int columns : new int[]{2, 3}) {
                s.capsuleLength = length;
                s.capsuleColumns = columns;
                for (boolean seconds : new boolean[]{false, true}) for (int level : new int[]{8, 88, 100}) {
                    state.level = level;
                    s.clockSeconds = seconds;
                    TrioState.sClockText = seconds ? "23:59:59" : "23:59";
                    try (Frame f = new Frame()) {
                        TrioRenderer.drawSizedState(f, 480, 400, state, s, 2f, true, false);
                        String id = columns + " cells, length " + length + " " + f.texts;
                        check(f.textBounds.size() == columns, "missing large capsule reading " + id);
                        for (int i = 0; i < columns; i++) for (int j = i + 1; j < columns; j++)
                            check(!f.textBounds.get(i).intersects(f.textBounds.get(j)), "capsule overlap " + id);
                    }
                }
            }
        } finally {
            TrioState.sClockText = clock;
        }
    }

    private static void readableDefaults() {
        TrioSettings settings = TrioSettings.fromBundle(new android.os.Bundle());
        settings.trioStyle = Prefs.STYLE_RING;
        TrioState state = new TrioState();
        check(settings.valueSize == 36, "first install and empty remote snapshots use the documented default");
        for (int zone : new int[]{0, 2}) for (int stroke : new int[]{4, 14, 16}) {
            settings.ringStroke = stroke;
            settings.ringZones = Prefs.decodeLayout("|||");
            settings.ringZones[zone] = new int[]{Prefs.PART_VALUE};
            TrioAppearance appearance = TrioAppearance.of(settings);
            check(TrioRenderer.maxValueEndSize(appearance) >= settings.valueEndSize,
                    "default fits both end slots: zone=" + zone + " stroke=" + stroke
                            + " max=" + TrioRenderer.maxValueEndSize(appearance));
            for (int level : new int[]{8, 88, 100}) {
                state.level = level;
                try (Frame frame = new Frame()) {
                    TrioRenderer.drawState(frame, 480, 400, state, settings);
                    check(Math.abs(frame.textSize - settings.valueEndSize) < 0.01f,
                            "default 36 is actually drawn at 36: zone=" + zone + " level=" + level
                                    + " stroke=" + stroke + " actual=" + frame.textSize);
                }
            }
            state.level = 88;
            settings.valueEndSize = 40;
            try (Frame frame = new Frame()) {
                TrioRenderer.drawState(frame, 480, 400, state, settings);
                check(frame.textSize > 36f, "both end slots can grow beyond the default");
            }
            settings.valueEndSize = Prefs.DEF_VALUE_SIZE;
        }
        settings.ringZones = Prefs.decodeLayout("3|6|7|");
        settings.showSim1 = true;
        TrioAppearance.Ring topText = TrioAppearance.of(settings).ring(88, false, -1, "5G", 2, false);
        check(Math.abs((topText.gapEnd() - topText.gapStart()) * topText.sweep() - 128f) < 0.01f,
                "text fitting retains its maximum opening budget");
        check(Math.abs(360f - topText.sweep() - 96f) < 0.01f,
                "signal beads keep their original opening and spacing");
        settings.ringZones = Prefs.decodeLayout("7|6|3|");
        TrioAppearance.Ring bottomText = TrioAppearance.of(settings).ring(88, false, -1, "5G", 2, false);
        check(Math.abs(360f - bottomText.sweep() - 128f) < 0.01f,
                "top and bottom text share the same maximum fitting budget");
        check(TrioGeometry.zoneTextRoomH(1, bottomText.parts)
                        <= 2f * (TrioGeometry.ZONE_CUT_BOTTOM - TrioGeometry.ZONE_CY[1] - 2.5f),
                "middle text cannot consume an occupied bottom band");
        settings.ringZones = Prefs.decodeLayout("3|6|5|");
        settings.mobileTypeMode = Prefs.MOBILE_TYPE_IN_RING;
        settings.valueEndSize = Prefs.MAX_RING_VALUE_SIZE;
        settings.clockSize = Prefs.MAX_CLOCK_SIZE;
        settings.typeSize = Prefs.MAX_TYPE_SIZE;
        state.mobileType = "5G";
        try (Frame frame = new Frame()) {
            TrioRenderer.drawState(frame, 480, 400, state, settings);
            check(frame.textBounds.size() == 3, "top, middle and bottom all paint their selected text");
            for (int a = 0; a < frame.textBounds.size(); a++) for (int b = a + 1; b < frame.textBounds.size(); b++) {
                check(!frame.textBounds.get(a).intersects(frame.textBounds.get(b)),
                        "enlarged text never consumes an occupied neighbouring band");
            }
        }
    }

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }

    private static void flexiblePairRows() {
        TrioState state=new TrioState();state.slotLevels=new int[]{4,2};
        state.mobileService=DuoPolicy.Radio.AVAILABLE;
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE})
        for(int zone:new int[]{0,1,2}) for(int shape:new int[]{0,1}) {
            TrioSettings settings=pairedSettings(style,zone,150);settings.pairShape=shape;
            settings.pairPitch=180;settings.pairBend=20;settings.pairX=30;settings.pairY=-25;
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                check(frame.circles.size()==8,"all three zones support both paired dot styles");
                float[] first=frame.circles.get(0), second=frame.circles.get(1);
                check(shape==1 ? Math.abs(first[1]-second[1])<.01f : Math.abs(first[1]-second[1])>.1f,
                        "horizontal stays flat and curved retains adjustable bend");
                for(float[] dot:frame.circles)check(dot[0]-dot[2]>=-.1f && dot[0]+dot[2]<=480.1f
                    && dot[1]-dot[2]>=-.1f && dot[1]+dot[2]<=400.1f,"offset and spacing fit actual view bounds");
            }
            state.mobileService=DuoPolicy.Radio.REGISTERING;
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                check(frame.circles.isEmpty(),"middle paired signals also suppress stale radio readings");
            }
            state.mobileService=DuoPolicy.Radio.AVAILABLE;
        }
    }

    private static void alignedSplitRows() {
        TrioState state=new TrioState();state.slotLevels=new int[]{4,2};
        state.mobileService=DuoPolicy.Radio.AVAILABLE;
        for(int zone:new int[]{0,2})for(int shape:new int[]{0,1})for(int mirror:new int[]{0,1})
        for(int cards:new int[]{1,2})for(int size:new int[]{50,100,200}) {
            TrioSettings settings=pairedSettings(Prefs.STYLE_RING,zone,150);
            settings.splitMode=1;settings.splitLink=0;settings.splitRightHeight=70;settings.splitRightY=12;
            settings.pairShape=shape;settings.pairMirror=mirror;settings.pairBend=20;settings.signalIconScale=size;
            state.slotLevels=cards==1?new int[]{4,-1}:new int[]{4,2};
            TrioAppearance a=TrioAppearance.of(settings);float[] transform=new float[3];
            TrioRenderer.designTransform(480,400,a,transform);
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                float top=Float.MAX_VALUE,bottom=-Float.MAX_VALUE;
                for(float[] dot:frame.circles){top=Math.min(top,dot[1]-dot[2]);bottom=Math.max(bottom,dot[1]+dot[2]);}
                float expected=(zone==0?TrioGeometry.sideTop(a):TrioGeometry.sideBottom(a))*transform[0]+transform[2];
                check(Math.abs((zone==0?top:bottom)-expected)<.05f,"information ink aligns with side ink for curved, flat and single SIM rows");
            }
        }
    }

    private static void trueEllipseRendering() {
        TrioSettings settings=TrioSettings.defaults();settings.splitMode=1;settings.splitLink=0;
        settings.splitLeftBend=80;settings.splitRightBend=15;
        settings.splitLeftTop=0;settings.splitLeftBottom=40;
        TrioState state=new TrioState();
        for(int level:new int[]{0,25,50,75,100}) {
            state.level=level;
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                check(frame.ellipseArcs.size()>=2,"both tracks use native smooth ellipse arcs");
                check(Math.abs(frame.ellipseArcs.get(0)[0]-160)<.001,"left arc retains configured horizontal axis");
                check(Math.abs(frame.ellipseArcs.get(1)[0]-30)<.001,"right arc has its independent ellipse axis");
                TrioGeometry.SplitRing shape=new TrioGeometry.SplitRing(TrioAppearance.of(settings));
                float actualLength=0;
                for(int side=0;side<Math.max(0,frame.ellipseArcs.size()-2);side++) {
                    float fraction=frame.ellipseArcs.get(side+2)[3]/frame.ellipseArcs.get(side)[3];
                    float n=fraction*TrioGeometry.SplitRing.STEPS;
                    int index=Math.min(TrioGeometry.SplitRing.STEPS-1,(int)n);
                    int first=side*(TrioGeometry.SplitRing.STEPS+1);
                    actualLength+=shape.distance[first+index]-shape.distance[first]
                        +(shape.distance[first+index+1]-shape.distance[first+index])*(n-index);
                }
                check(Math.abs(actualLength-shape.length*level/100f)<.01f,"battery percentage follows actual unequal ellipse arc lengths");
            }
        }
    }

    private static void centrePairDuringCharging() {
        TrioState state=new TrioState();state.level=70;state.slotLevels=new int[]{4,2};
        state.mobileService=DuoPolicy.Radio.AVAILABLE;state.wifiPresent=true;state.wifiLevel=3;
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE})for(boolean charging:new boolean[]{false,true}) {
            TrioSettings settings=TrioSettings.defaults();settings.trioStyle=style;
            settings.signalMode=Prefs.SIGNAL_OUT_RING;settings.showMobile=false;
            settings=TrioZones.withPiece(settings,1,TrioZones.Part.SIM_PAIR);
            settings.chargingShowsValue=true;state.charging=charging;
            settings=TrioSettings.fromBundle(settings.toBundle());
            try(Frame frame=new Frame()) {
                TrioRenderer.drawState(frame,480,400,state,settings);
                check(frame.circles.size()==8,"centre placement displays both SIMs after outside mode, during Wi-Fi and charging");
            }
        }
        TrioSettings settings=TrioSettings.defaults();settings.roleColors=true;
        settings=TrioZones.withPiece(settings,0,TrioZones.Part.BOLT);state.charging=true;
        for(int split:new int[]{0,1}) {
            settings.splitMode=split;
            settings.showBolt=true;
            int role=TrioRenderer.roleColor(TrioAppearance.of(settings),70,true,false,false,state.foreground());
            try(Frame shown=new Frame();Frame hidden=new Frame()) {
                TrioRenderer.drawState(shown,480,400,state,settings);
                settings.showBolt=false;
                TrioRenderer.drawState(hidden,480,400,state,settings);
                check(shown.pathColors.size()==hidden.pathColors.size()+1,"hidden mode removes exactly the charging bolt path");
                check(shown.arcColors.contains(role)&&hidden.arcColors.contains(role),"charging ring retains its role color with bolt hidden");
            }
        }
    }

    private static float[] designDot(float[] dot, float[] transform) {
        return new float[]{(dot[0]-transform[1])/transform[0],(dot[1]-transform[2])/transform[0],dot[2]/transform[0]};
    }
    private static void physicalSizing() {
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE})
        for(float density:new float[]{1.5f,2f,3f,4f}) {
            TrioSettings s=TrioSettings.defaults();s.enabled=true;s.trioStyle=style;
            s=TrioZones.withPiece(s,1,TrioZones.Part.VALUE);
            TrioState state=new TrioState();state.level=84;state.useTint=true;state.tintColor=0xffffffff;
            double initial=0, initialInk=0;
            for(int percent:new int[]{100,150,200,300}) {
                s.glyphScale=percent;
                TrioSizing.Metrics m=TrioSizing.measure(TrioAppearance.of(s),density,2000,3000);
                check(!m.limited,"unbounded physical scale remains available");
                if(percent==100) initial=m.scale;
                check(Math.abs(m.scale/initial-percent/100.0)<.001,"overall scaling is applied exactly once");
                try(Frame frame=new Frame(new BufferedImage(m.width,m.height,BufferedImage.TYPE_INT_ARGB).createGraphics())) {
                    TrioRenderer.drawSizedState(frame,m.width,m.height,state,s,m.scale,false);
                    double height=frame.textBounds.get(0).getHeight();
                    if(percent==100) initialInk=height;
                    check(Math.abs(height/initialInk-percent/100.0)<.01,
                            "actual painted digits enlarge by the requested percentage without double scaling");
                    check(frame.texts.contains("84"),"physical-size renderer paints the configured percentage");
                    for(java.awt.geom.Rectangle2D ink:frame.textBounds)
                        check(ink.getMinX()>=-1 && ink.getMinY()>=-1 && ink.getMaxX()<=m.width+1 && ink.getMaxY()<=m.height+1,
                                "measured physical host contains the actual text");
                }
            }
            s.glyphScale=150;
            s=TrioZones.withPiece(s,2,TrioZones.Part.SIM_PAIR);
            TrioSizing.Metrics before=TrioSizing.measure(TrioAppearance.of(s),density,2000,3000);
            s.signalIconScale=200;s.simStackGap=300;s.pairBend=30;
            TrioSizing.Metrics after=TrioSizing.measure(TrioAppearance.of(s),density,2000,3000);
            check(Math.abs(before.scale-after.scale)<.0001,"larger signal does not shrink battery text when space exists");
            check(after.height>=before.height && after.width>=before.width,"signal growth reserves additional host space");
            s.glyphScale=300;
            int capacity=Math.round(24*density);
            TrioSizing.Metrics bounded=TrioSizing.measure(TrioAppearance.of(s),density,capacity,2000);
            check(bounded.limited && bounded.height<=capacity,"surface-height limit is explicit and respected");
            TrioSizing.Bounds bounds=TrioSizing.bounds(TrioAppearance.of(s));
            check(bounds.height*bounded.scale<=capacity+.01,"limited scale fits the actual full ink bounds");
            float[] granted=new float[3];
            check(TrioSizing.transform(18,12,TrioAppearance.of(s),bounded.scale,granted),
                    "a temporarily smaller vendor drawable still has a transform");
            check(bounds.width*granted[0]<=18.01 && bounds.height*granted[0]<=12.01,
                    "the final drawable bounds cannot crop a larger requested scale");
            TrioSizing.Metrics narrow=TrioSizing.measure(TrioAppearance.of(s),density,2000,30);
            check(narrow.limited && narrow.width<=30,"horizontal space is bounded too");
            s.glyphScale=300;
            check(TrioSettings.fromBundle(s.toBundle()).glyphScale==300,"300 percent survives framework transport");
        }
    }

    private static void wholeSignalScale() {
        TrioState state=new TrioState();state.level=70;state.slotLevels=new int[]{4,2};
        state.mobileService=DuoPolicy.Radio.AVAILABLE;
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE})
        for(int zone:new int[]{0,1,2})for(int shape:new int[]{0,1}) {
            TrioSettings baseline=pairedSettings(style,zone,50);baseline.pairShape=shape;baseline.pairX=15;baseline.pairY=-5;
            for(int size:new int[]{50,150,200}) {
                TrioSettings resized=baseline.copy();resized.signalIconScale=size;
                float[] baseTransform=new float[3],sizeTransform=new float[3];
                TrioRenderer.designTransform(480,400,TrioAppearance.of(baseline),baseTransform);
                TrioRenderer.designTransform(480,400,TrioAppearance.of(resized),sizeTransform);
                try(Frame before=new Frame();Frame after=new Frame()) {
                    TrioRenderer.drawState(before,480,400,state,baseline);
                    TrioRenderer.drawState(after,480,400,state,resized);
                    check(before.circles.size()==8&&after.circles.size()==8,"scaling preserves both SIM identities");
                    float[] b0=designDot(before.circles.get(0),baseTransform),b1=designDot(before.circles.get(1),baseTransform);
                    float[] b4=designDot(before.circles.get(4),baseTransform);
                    float[] a0=designDot(after.circles.get(0),sizeTransform),a1=designDot(after.circles.get(1),sizeTransform);
                    float[] a4=designDot(after.circles.get(4),sizeTransform);
                    float[] b3=designDot(before.circles.get(3),baseTransform),a3=designDot(after.circles.get(3),sizeTransform);
                    check(Math.abs((b0[0]+b3[0])/2-(a0[0]+a3[0])/2)<.02,"position offset is not multiplied by overall icon size");
                    float factor=size/100f;
                    check(Math.abs(a0[2]-b0[2]*factor)<.02,"overall size scales dot diameter");
                    check(Math.abs((a1[0]-a0[0])-(b1[0]-b0[0])*factor)<.02,"overall size scales horizontal spacing");
                    check(Math.abs((a4[1]-a0[1])-(b4[1]-b0[1])*factor)<.02,"overall size scales SIM row spacing");
                    check(Math.abs((a1[1]-a0[1])-(b1[1]-b0[1])*factor)<.02,"overall size scales curved row geometry");
                    for(float[] dot:after.circles)check(dot[0]-dot[2]>=-.1f&&dot[0]+dot[2]<=480.1f
                        &&dot[1]-dot[2]>=-.1f&&dot[1]+dot[2]<=400.1f,"large signal groups fit measured bounds");
                }
            }
            TrioSettings thicker=baseline.copy();thicker.dotScale=150;
            float[] bTransform=new float[3],tTransform=new float[3];
            TrioRenderer.designTransform(480,400,TrioAppearance.of(baseline),bTransform);
            TrioRenderer.designTransform(480,400,TrioAppearance.of(thicker),tTransform);
            try(Frame before=new Frame();Frame after=new Frame()) {
                TrioRenderer.drawState(before,480,400,state,baseline);TrioRenderer.drawState(after,480,400,state,thicker);
                float[] b0=designDot(before.circles.get(0),bTransform),b1=designDot(before.circles.get(1),bTransform);
                float[] a0=designDot(after.circles.get(0),tTransform),a1=designDot(after.circles.get(1),tTransform);
                check(Math.abs(a0[2]-b0[2]*1.5f)<.02,"thickness controls radius separately");
                check(Math.abs((a1[0]-a0[0])-(b1[0]-b0[0]))<.02,"thickness does not scale pair dot spacing");
            }
        }
        for(int style:new int[]{Prefs.STYLE_RING,Prefs.STYLE_CAPSULE}) {
            TrioSettings baseline=TrioSettings.defaults();baseline.trioStyle=style;baseline.signalMode=Prefs.SIGNAL_IN_RING;
            baseline=TrioZones.withPiece(baseline,0,TrioZones.Part.SIM_1);
            TrioSettings resized=baseline.copy();resized.signalIconScale=200;
            float[] bt=new float[3],at=new float[3];TrioRenderer.designTransform(480,400,TrioAppearance.of(baseline),bt);
            TrioRenderer.designTransform(480,400,TrioAppearance.of(resized),at);
            try(Frame before=new Frame();Frame after=new Frame()) {
                TrioRenderer.drawState(before,480,400,state,baseline);TrioRenderer.drawState(after,480,400,state,resized);
                check(before.circles.size()==4&&after.circles.size()==4,"independently placed SIM rows also support overall scale");
                float[] b0=designDot(before.circles.get(0),bt),b1=designDot(before.circles.get(1),bt);
                float[] a0=designDot(after.circles.get(0),at),a1=designDot(after.circles.get(1),at);
                check(Math.abs((a1[0]-a0[0])-2*(b1[0]-b0[0]))<.02,"single-row spacing scales with its dots");
                check(Math.abs(a0[2]-2*b0[2])<.02,"single-row radius scales with whole icon");
            }
        }
    }
}
