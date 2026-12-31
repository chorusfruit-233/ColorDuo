/* SPDX-License-Identifier: GPL-3.0-only */
package io.github.yixing233.hyperduo;

import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Measures glyphs and reserves expandable QS header space with reversible shared ownership. */
final class ColorOsSizing {
    private static final Map<ViewGroup, ClipState> CLIPS = new WeakHashMap<>();
    private static final Map<ViewGroup, HeightState> HEIGHTS = new WeakHashMap<>();
    // A seamless frame redraws a source view; it does not contain that source's meter.
    private static final Map<ViewGroup, Mirror> MIRRORS = new WeakHashMap<>();
    private final Set<ViewGroup> held = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<ViewGroup> heights = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<ViewGroup> mirrors = Collections.newSetFromMap(new IdentityHashMap<>());

    private final Offset batteryOffset = new Offset(), stripOffset = new Offset();
    private float offsetX, offsetY;

    /** Add a displacement to the current OEM animation. Undo only the writes we still own. */
    private static final class Offset {
        View view;
        float originalX, originalY, lastX, lastY;

        float appliedX(View v) {
            return view == v && v.getTranslationX() == lastX ? lastX - originalX : 0f;
        }

        float appliedY(View v) {
            return view == v && v.getTranslationY() == lastY ? lastY - originalY : 0f;
        }

        void move(View v, float dx, float dy) {
            if (view != v || dx == 0f && dy == 0f) clear();
            if (v == null || dx == 0f && dy == 0f) return;
            if (view == null || v.getTranslationX() != lastX) originalX = v.getTranslationX();
            if (view == null || v.getTranslationY() != lastY) originalY = v.getTranslationY();
            view = v;
            lastX = originalX + dx;
            lastY = originalY + dy;
            if (v.getTranslationX() != lastX) v.setTranslationX(lastX);
            if (v.getTranslationY() != lastY) v.setTranslationY(lastY);
        }

        void clear() {
            if (view == null) return;
            if (view.getTranslationX() == lastX) view.setTranslationX(originalX);
            if (view.getTranslationY() == lastY) view.setTranslationY(originalY);
            view = null;
        }
    }

    void placeReadings(View meter, View readings) {
        // A nested strip already inherits the meter translation in the QS and notification rows.
        stripOffset.move(readings != null && readings.getParent() != meter ? readings : null, offsetX, offsetY);
    }

    private static final class Ink {
        final int top,bottom;
        final boolean replay;
        Ink(int top,int bottom,boolean replay) { this.top=top;this.bottom=bottom;this.replay=replay; }
    }

    private static final class Mirror {
        WeakReference<View> source=new WeakReference<>(null);
        boolean attached;
    }

    /** Return true only once, so the caller can install reversible lifecycle listeners. */
    static boolean trackMirror(ViewGroup frame,View source) {
        Mirror mirror=MIRRORS.get(frame);
        boolean fresh=mirror==null;
        if(fresh) { mirror=new Mirror();MIRRORS.put(frame,mirror); }
        mirror.source=new WeakReference<>(source);
        mirror.attached=frame.isAttachedToWindow();
        return fresh;
    }

    static View mirrorSource(ViewGroup frame) {
        Mirror mirror = MIRRORS.get(frame);
        return mirror != null && mirror.attached ? mirror.source.get() : null;
    }

    static void mirrorAttached(ViewGroup frame,boolean attached) {
        Mirror mirror=MIRRORS.get(frame);
        if(mirror!=null) mirror.attached=attached;
    }

    java.util.List<ViewGroup> mirrorFrames() { return new ArrayList<>(mirrors); }
    static java.util.List<ViewGroup> trackedMirrors() { return new ArrayList<>(MIRRORS.keySet()); }
    static void clearMirrors() { MIRRORS.clear(); }

    static String describe(View view) {
        HeightState height=HEIGHTS.get(view);
        ClipState clip=CLIPS.get(view);
        return (height==null?"allocation=native":"nativeLpH="+height.nativeHeight
                +" nativeMinH="+height.nativeMinimum+" allocatedH="+height.writtenHeight
                +" allocatedMinH="+height.writtenMinimum
                +" nativeWidgetMinH="+height.nativeWidgetMinimum
                +" allocatedWidgetMinH="+height.writtenWidgetMinimum)
                +(clip==null?"":" nativeClip="+clip.nativeClip+" nativeClipH="+clip.nativeClipHeight
                +" overflowLease="+clip.owners.containsValue(Boolean.TRUE));
    }

    private static final class Surface {
        final ViewGroup view;
        final boolean expandable,keepCenter;
        int location;
        Surface(ViewGroup view,boolean expandable) { this(view,expandable,false); }
        Surface(ViewGroup view,boolean expandable,boolean keepCenter) {
            this.view=view;this.expandable=expandable;this.keepCenter=keepCenter;
        }
    }

    private static final class HeightState {
        int nativeHeight,nativeMinimum,nativeMeasured,writtenHeight,writtenMinimum;
        int nativeWidgetMinimum,writtenWidgetMinimum;
        boolean writing;
        final java.lang.reflect.Method widgetMinimum,widgetMinimumSetter;
        final boolean exactWrap;
        final Map<ColorOsSizing,Integer> owners=new WeakHashMap<>();
        HeightState(ViewGroup view) {
            nativeHeight=writtenHeight=view.getLayoutParams().height;
            nativeMinimum=writtenMinimum=view.getMinimumHeight();
            nativeMeasured=nativeHeight>0?nativeHeight:view.getHeight();
            java.lang.reflect.Method getter=null;
            try { getter=view.getClass().getMethod("getMinHeight");getter.setAccessible(true); }
            catch(ReflectiveOperationException | RuntimeException ignored) { }
            widgetMinimum=getter;
            java.lang.reflect.Method setter=null;
            if(getter!=null) try {
                setter=view.getClass().getMethod("setMinHeight",int.class);setter.setAccessible(true);
            } catch(ReflectiveOperationException | RuntimeException ignored) { }
            widgetMinimumSetter=setter;
            nativeWidgetMinimum=writtenWidgetMinimum=readWidgetMinimum(view);
            boolean constrained=getter!=null;
            for(Class<?> type=view.getClass();type!=null && !constrained;type=type.getSuperclass())
                constrained="androidx.constraintlayout.widget.ConstraintLayout".equals(type.getName());
            exactWrap=constrained;
        }
        int readWidgetMinimum(View view) {
            if(widgetMinimum==null) return 0;
            try { return ((Number)widgetMinimum.invoke(view)).intValue(); }
            catch(ReflectiveOperationException | RuntimeException ignored) { return 0; }
        }
        int heightFor(int minimum) {
            if(owners.isEmpty()) return nativeHeight;
            if(nativeHeight>0) return Math.max(nativeHeight,minimum);
            // ConstraintLayout's own minHeight is distinct from View.minimumHeight.
            // Keep an explicit height for parents which do honor LayoutParams.
            if(nativeHeight==ViewGroup.LayoutParams.WRAP_CONTENT && exactWrap)
                return Math.max(minimum,Math.max(nativeMinimum,nativeWidgetMinimum));
            return nativeHeight;
        }
        void readNative(ViewGroup view) {
            if(view.getLayoutParams().height!=writtenHeight) {
                nativeHeight=view.getLayoutParams().height;
                if(nativeHeight>0) nativeMeasured=nativeHeight;
            }
            if(view.getMinimumHeight()!=writtenMinimum) nativeMinimum=view.getMinimumHeight();
            int widget=readWidgetMinimum(view);
            if(widget!=writtenWidgetMinimum) nativeWidgetMinimum=widget;
        }
        int floor() { return Math.max(nativeWidgetMinimum,Math.max(nativeMinimum,nativeHeight>0?nativeHeight:exactWrap?0:nativeMeasured)); }
        void apply(ViewGroup view) {
            int required=nativeMinimum;
            for(int value:owners.values()) required=Math.max(required,value);
            writtenMinimum=required;
            // Preserve MATCH_PARENT and ConstraintLayout's 0dp matching semantics.
            writtenHeight=heightFor(required);
            int widgetRequired=owners.isEmpty()?nativeWidgetMinimum:Math.max(nativeWidgetMinimum,required);
            writing=true;
            try {
                if(view.getMinimumHeight()!=writtenMinimum) view.setMinimumHeight(writtenMinimum);
                // OplusQuickStatusBarHeader measures this row directly with AT_MOST;
                // that bypasses LayoutParams.height. Its 0dp children depend on the
                // ConstraintLayout solver minimum, not View.minimumHeight.
                if(widgetMinimumSetter!=null && readWidgetMinimum(view)!=widgetRequired) {
                    try { widgetMinimumSetter.invoke(view,widgetRequired); }
                    catch(ReflectiveOperationException | RuntimeException ignored) { }
                }
                writtenWidgetMinimum=readWidgetMinimum(view);
                ViewGroup.LayoutParams params=view.getLayoutParams();
                if(params.height!=writtenHeight) { params.height=writtenHeight;view.setLayoutParams(params); }
            } finally { writing=false; }
        }
    }

    private static final class ClipState {
        final boolean children,padding;
        boolean adjustedFade;
        // During a crossfade HWUI can composite overlapping children into a
        // layer bounded by the original row, even with clipChildren disabled.
        // Only opt out for replay nodes that actually have overflowing ink.
        void updateFade(ViewGroup view) {
            boolean outside=false;
            for(Ink ink:overflow.values()) {
                if(ink.replay && (ink.top<0 || ink.bottom>view.getHeight())) {
                    outside=true;
                    break;
                }
            }
            if(outside==adjustedFade || (outside && !view.getHasOverlappingRendering())) return;
            view.forceHasOverlappingRendering(!outside);
            adjustedFade=outside;
            view.invalidate();
        }

        Rect nativeClip,writtenClip;
        int nativeClipHeight;
        boolean writing;
        final Map<ColorOsSizing,Boolean> owners=new WeakHashMap<>();
        final Map<ColorOsSizing,Ink> overflow=new WeakHashMap<>();
        ClipState(ViewGroup view) {
            children=view.getClipChildren();padding=view.getClipToPadding();
            nativeClip=copy(view.getClipBounds());writtenClip=copy(nativeClip);nativeClipHeight=view.getHeight();
        }
        void apply(ViewGroup view) {
            Rect latest=view.getClipBounds();
            if(!same(latest,writtenClip)) { nativeClip=copy(latest);nativeClipHeight=nativeClipHeight(view); }
            boolean relax=owners.containsValue(Boolean.TRUE);
            boolean clipChildren=relax?false:children,clipPadding=relax?false:padding;
            if(view.getClipChildren()!=clipChildren) view.setClipChildren(clipChildren);
            if(view.getClipToPadding()!=clipPadding) view.setClipToPadding(clipPadding);
            updateFade(view);
            Rect target=expandedClip(view);
            writtenClip=copy(target);
            if(!same(latest,target)) {
                writing=true;
                try { view.setClipBounds(target); } finally { writing=false; }
            }
        }
        Rect expandedClip(ViewGroup view) {
            Rect target=copy(nativeClip);
            // Preserve deliberate partial animation clips. A full-height clip can
            // include overflow without changing the animation's measured bounds.
            if(target!=null && target.top<=0 && target.bottom>=nativeClipHeight) {
                int height=Math.max(view.getHeight(),view.getMinimumHeight());
                if(view.getLayoutParams()!=null) height=Math.max(height,view.getLayoutParams().height);
                target.bottom=Math.max(target.bottom,height);
                for(Ink ink:overflow.values()) {
                    target.top=Math.min(target.top,ink.top);
                    target.bottom=Math.max(target.bottom,ink.bottom);
                }
            }
            return target;
        }
    }

    TrioSizing.Metrics measure(ViewGroup meter,View image,TrioAppearance appearance) {
        return measure(meter, image, appearance, false);
    }

    TrioSizing.Metrics measure(ViewGroup meter, View image, TrioAppearance appearance, boolean outside) {
        float density=meter.getResources().getDisplayMetrics().density;
        Surface found=surface(meter);
        ViewGroup surface=found.view;
        int maxHeight=Math.round(20f*density),maxWidth=Math.round(180f*density);
        float centre = Float.NaN;
        if(surface!=null) {
            if(surface.getWidth()>0) maxWidth=Math.max(Math.round(24f*density),surface.getWidth()/2);
            if(found.expandable) {
                View root=surface.getRootView();
                int[] origin=new int[2],position=new int[2];
                root.getLocationInWindow(origin);surface.getLocationInWindow(position);
                int overhead=image.getPaddingTop()+image.getPaddingBottom()+margins(image);
                for(ViewParent p=image.getParent();p instanceof ViewGroup;p=p.getParent()) {
                    ViewGroup group=(ViewGroup)p;
                    overhead+=group.getPaddingTop()+group.getPaddingBottom()+margins(group);
                    if(group==surface) break;
                }
                if(root.getHeight()>0) maxHeight=Math.max(1,root.getHeight()-root.getPaddingBottom()
                        -Math.max(0,position[1]-origin[1])-overhead);
            } else if(surface.getHeight()>0) {
                int content=surface.getHeight()-surface.getPaddingTop()-surface.getPaddingBottom();
                ViewGroup.LayoutParams params=surface.getLayoutParams();
                if(params!=null && params.height>0) content=Math.min(content,
                        params.height-surface.getPaddingTop()-surface.getPaddingBottom());
                maxHeight=Math.max(1,content);
                if(image.getHeight()>0) {
                    int[] origin=new int[2],position=new int[2];
                    surface.getLocationInWindow(origin);image.getLocationInWindow(position);
                    // Location already contains our last offset. Never feed that displacement back
                    // into sizing, or each layout pass can shrink the icon a little further.
                    centre = position[1] - origin[1] + image.getHeight() * .5f - Math.round(batteryOffset.appliedY(meter));
                    maxHeight=Math.min(maxHeight,Math.max(1,(int)Math.floor(2*Math.min(centre-surface.getPaddingTop(),
                            surface.getHeight()-surface.getPaddingBottom()-centre))));
                }
            }
        }
        offsetX = appearance.glyphDx * density * .5f;
        // Keep the OEM end anchor. Limit a large capsule only while its row has a live alert.
        if (ColorOsAlerts.active()) {
            int room = alertRoom(found, image, Math.round(offsetX - batteryOffset.appliedX(meter)));
            maxWidth = Math.min(maxWidth, Math.max(Math.round(12f * density), room));
        }
        TrioSizing.Metrics metrics=TrioSizing.measure(appearance,density,maxHeight,maxWidth,outside);
        offsetY = appearance.glyphDy * density * .5f;
        if (offsetY != 0f && Float.isFinite(centre)) {
            float up = Math.max(0f, centre - metrics.height * .5f - surface.getPaddingTop());
            float down = Math.max(0f, surface.getHeight() - surface.getPaddingBottom() - centre - metrics.height * .5f);
            offsetY = Math.max(-up, Math.min(offsetY, down));
        }
        batteryOffset.move(meter, offsetX, offsetY);
        if (stripOffset.view != null) placeReadings(meter, stripOffset.view);
        Set<ViewGroup> requiredHeights=Collections.newSetFromMap(new IdentityHashMap<>());
        Map<ViewGroup,Boolean> clips=new IdentityHashMap<>();
        Map<ViewGroup,Ink> overflow=new IdentityHashMap<>();
        if(found.expandable) reservePath((ViewGroup)image.getParent(),found,
                metrics.height+image.getPaddingTop()+image.getPaddingBottom()+margins(image),requiredHeights);
        if(surface!=null && (found.expandable || metrics.height>Math.round(20f*density) || offsetX!=0f || offsetY!=0f))
            clipPath((ViewGroup)image.getParent(),found,clips);
        if(found.keepCenter) {
            // The real control-center row and its seamless copy share a native
            // center. Let the centered header grow inside that row, not grow the
            // row itself: 80 -> 120px otherwise moves the real glyph down 20px.
            Ink ink=sourceInk(image,surface,metrics.height);
            if(ink!=null) {
                overflow.put(surface,ink);
                clips.put(surface,ink.top<0 || ink.bottom>surface.getHeight());
            }
        }

        Set<ViewGroup> requiredMirrors=Collections.newSetFromMap(new IdentityHashMap<>());
        for(Map.Entry<ViewGroup,Mirror> entry:MIRRORS.entrySet()) {
            ViewGroup frame=entry.getKey();Mirror mirror=entry.getValue();View source=mirror.source.get();
            Ink ink=source==null || !mirror.attached?null:sourceInk(image,source,metrics.height);
            Surface target=surface(frame);
            if(ink==null || !target.expandable) continue;
            requiredMirrors.add(frame);mirrors.add(frame);
            // Seamless frames are centered and animated using the native row's
            // dimensions. Growing an 88px source's 70px row shifts the clone by
            // 9px at handoff. Keep all replay layout/measure inputs native and
            // allow the source's ink to overflow those bounds instead.
            clipMirrorPath(frame,target.view,ink,clips,overflow);
        }
        for(ViewGroup frame:mirrors.toArray(new ViewGroup[0]))
            if(!requiredMirrors.contains(frame)) releaseMirror(frame);
        for(ViewGroup group:heights.toArray(new ViewGroup[0]))
            if(!requiredHeights.contains(group)) releaseHeight(group);

        for(ViewGroup group:held.toArray(new ViewGroup[0])) if(!clips.containsKey(group)) releaseClip(group);
        for(Map.Entry<ViewGroup,Boolean> entry:clips.entrySet()) {
            ViewGroup group=entry.getKey();
            ClipState state=CLIPS.get(group);
            if(state==null) { state=new ClipState(group);CLIPS.put(group,state); }
            state.owners.put(this,entry.getValue());
            if(overflow.containsKey(group)) state.overflow.put(this,overflow.get(group));
            else state.overflow.remove(this);
            held.add(group);state.apply(group);
        }
        return metrics;
    }

    private static Ink sourceInk(View image,View source,int height) {
        float top=(image.getHeight()-height)/2f;
        View view=image;
        while(view!=source) {
            if(!(view.getParent() instanceof View)) return null;
            top+=view.getTop()+view.getTranslationY()-((View)view.getParent()).getScrollY();
            view=(View)view.getParent();
        }
        return new Ink(Math.min(0,(int)Math.floor(top)),Math.max(source.getHeight(),(int)Math.ceil(top+height)),false);
    }

    private static void clipMirrorPath(ViewGroup frame,ViewGroup surface,Ink ink,
                                       Map<ViewGroup,Boolean> clips,Map<ViewGroup,Ink> overflow) {
        float top=ink.top,bottom=ink.bottom;
        for(ViewGroup group=frame;group!=null;) {
            clips.put(group,true);
            Ink previous=overflow.get(group);
            int first=(int)Math.floor(top),last=(int)Math.ceil(bottom);
            overflow.put(group,new Ink(previous==null?first:Math.min(first,previous.top),
                    previous==null?last:Math.max(last,previous.bottom),true));
            if(group==surface || !(group.getParent() instanceof ViewGroup)) break;
            ViewGroup parent=(ViewGroup)group.getParent();
            float pivot=group.getPivotY(),scale=group.getScaleY();
            float offset=group.getTop()+group.getTranslationY()-parent.getScrollY();
            float a=pivot+(top-pivot)*scale+offset,b=pivot+(bottom-pivot)*scale+offset;
            top=Math.min(a,b);bottom=Math.max(a,b);group=parent;
        }
    }

    private void reservePath(ViewGroup first,Surface surface,int required,Set<ViewGroup> groups) {
        for(ViewGroup group=first;group!=null;) {
            if(group==surface.view && surface.keepCenter) break;
            groups.add(group);
            required+=group.getPaddingTop()+group.getPaddingBottom();
            required=acquireHeight(group,required)+margins(group);
            if(group==surface.view) break;
            group=group.getParent() instanceof ViewGroup?(ViewGroup)group.getParent():null;
        }
    }

    private static void clipPath(ViewGroup first,Surface surface,Map<ViewGroup,Boolean> clips) {
        for(ViewGroup group=first;group!=null && group!=surface.view;) {
            clips.put(group,true);
            group=group.getParent() instanceof ViewGroup?(ViewGroup)group.getParent():null;
        }
        if(surface.expandable) clips.put(surface.view,false);
    }

    /** Expanded headers can receive a cached small spec even after LayoutParams grew. */
    static int retainMeasureSpec(View view,int requested) {
        HeightState state=HEIGHTS.get(view);
        if(state==null || state.owners.isEmpty()) return requested;
        state.readNative((ViewGroup)view);state.apply((ViewGroup)view);
        int required=Math.max(state.writtenMinimum,state.writtenHeight);
        if(View.MeasureSpec.getMode(requested)==View.MeasureSpec.UNSPECIFIED
                || View.MeasureSpec.getSize(requested)>=required) return requested;
        return View.MeasureSpec.makeMeasureSpec(required,View.MeasureSpec.EXACTLY);
    }

    /** Retain the current allocation when native configuration/animation code rewrites it. */
    static ViewGroup.LayoutParams retainLayoutParams(View view,ViewGroup.LayoutParams requested) {
        HeightState state=HEIGHTS.get(view);
        if(state==null || state.writing || state.owners.isEmpty() || requested==null) return requested;
        // Margin/width-only writes often pass the already-owned height back unchanged.
        if(requested.height!=state.writtenHeight) {
            state.nativeHeight=requested.height;
            if(state.nativeHeight>0) state.nativeMeasured=state.nativeHeight;
        }
        int minimum=Math.max(state.nativeMinimum,state.nativeWidgetMinimum);
        for(int value:state.owners.values()) minimum=Math.max(minimum,value);
        state.writtenHeight=state.heightFor(minimum);
        requested.height=state.writtenHeight;
        return requested;
    }

    static int retainMinimumHeight(View view,int requested) {
        HeightState state=HEIGHTS.get(view);
        if(state==null || state.writing || state.owners.isEmpty()) return requested;
        if(requested!=state.writtenMinimum) state.nativeMinimum=requested;
        for(int value:state.owners.values()) requested=Math.max(requested,value);
        state.writtenMinimum=requested;
        return requested;
    }

    static int retainWidgetMinimumHeight(View view,int requested) {
        HeightState state=HEIGHTS.get(view);
        if(state==null || state.writing || state.owners.isEmpty()) return requested;
        if(requested!=state.writtenWidgetMinimum) state.nativeWidgetMinimum=requested;
        for(int value:state.owners.values()) requested=Math.max(requested,value);
        state.writtenWidgetMinimum=requested;
        return requested;
    }

    static Rect retainClipBounds(View view,Rect requested) {
        ClipState state=CLIPS.get(view);
        if(state==null || state.writing || state.owners.isEmpty()) return requested;
        if(same(requested,state.writtenClip)) return requested;
        Rect nativeRequest=copy(requested);
        if(nativeRequest!=null && state.nativeClip!=null && state.writtenClip!=null
                && nativeRequest.top==state.writtenClip.top && nativeRequest.bottom==state.writtenClip.bottom) {
            nativeRequest.top=state.nativeClip.top;nativeRequest.bottom=state.nativeClip.bottom;
        }
        state.nativeClip=nativeRequest;state.nativeClipHeight=nativeClipHeight((ViewGroup)view);
        Rect target=state.expandedClip((ViewGroup)view);
        state.writtenClip=copy(target);
        return target;
    }

    private static int nativeClipHeight(ViewGroup view) {
        HeightState state=HEIGHTS.get(view);
        if(state==null) return view.getHeight();
        if(state.nativeHeight>0) return state.nativeHeight;
        int minimum=Math.max(state.nativeMinimum,state.nativeWidgetMinimum);
        return state.exactWrap && minimum>0?minimum:Math.max(state.nativeMeasured,minimum);
    }

    private int acquireHeight(ViewGroup view,int required) {
        if(view.getLayoutParams()==null) return required;
        HeightState state=HEIGHTS.get(view);
        if(state==null) { state=new HeightState(view);HEIGHTS.put(view,state); }
        state.readNative(view);
        int ownRequired=Math.max(required,state.floor());
        state.owners.put(this,ownRequired);heights.add(view);state.apply(view);
        return ownRequired;
    }

    private void releaseHeight(ViewGroup view) {
        heights.remove(view);
        HeightState state=HEIGHTS.get(view);
        if(state==null) return;
        state.readNative(view);state.owners.remove(this);state.apply(view);
        if(state.owners.isEmpty()) HEIGHTS.remove(view);
    }

    private static int margins(View view) {
        ViewGroup.LayoutParams params=view.getLayoutParams();
        if(!(params instanceof ViewGroup.MarginLayoutParams)) return 0;
        ViewGroup.MarginLayoutParams margins=(ViewGroup.MarginLayoutParams)params;
        return Math.max(0,margins.topMargin)+Math.max(0,margins.bottomMargin);
    }

    static int stripBoundary(ViewGroup strip) {
        if (!ColorOsAlerts.active() || strip.getWidth() <= 0) return 0;
        Surface found = surface(strip);
        int room = alertRoom(found, strip, 0);
        return Math.max(0, strip.getWidth() - room);
    }

    private static int alertRoom(Surface found, View child, int correction) {
        ColorOsAlerts.Area alert = ColorOsAlerts.area(found.location);
        if (alert == ColorOsAlerts.Area.EMPTY || child.getWidth() <= 0) return Integer.MAX_VALUE;
        ViewGroup bar = found.view;
        boolean rtl = bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int[] origin = new int[2], position = new int[2];
        bar.getLocationInWindow(origin);
        child.getLocationInWindow(position);
        int end = position[0] - origin[0] + correction + (rtl ? 0 : child.getWidth());
        int gap = Math.round(5f * child.getResources().getDisplayMetrics().density);
        return alert.room(bar.getWidth(), end, rtl, gap);
    }

    private static Surface surface(ViewGroup meter) {
        ViewGroup fixed=null,header=null,fallback=null,notificationRow=null;
        int location=0;
        for(ViewParent p=meter.getParent();p instanceof ViewGroup;p=p.getParent()) {
            ViewGroup group=(ViewGroup)p;
            String type=group.getClass().getSimpleName(),name="";
            if(group.getId()!=View.NO_ID) try {
                name=group.getResources().getResourceEntryName(group.getId());
            } catch(RuntimeException ignored) { }
            if("qs_status_bar_container_layout".equals(name)) {
                // OS17 uses a centered horizontal LinearLayout; older layouts
                // may be RelativeLayout and retain their existing allocation.
                boolean centered=group instanceof LinearLayout
                        && ((LinearLayout)group).getOrientation()==LinearLayout.HORIZONTAL
                        && (((LinearLayout)group).getGravity() & Gravity.VERTICAL_GRAVITY_MASK)==Gravity.CENTER_VERTICAL;
                return new Surface(group,true,centered);
            }
            if("qs_fake_status_layout".equals(name)
                    || "separateqs_fake_status_layout".equals(name)
                    || "simple_qs_fake_status_layout".equals(name)) return new Surface(group,true);
            if("header_container".equals(name)) notificationRow=group;
            if(notificationRow!=null && ("OplusQSSimpleHeader".equals(type) || "simple_qs_footer".equals(name)))
                return new Surface(notificationRow,true);
            if(type.contains("QuickStatusBarHeader") || "quick_status_bar_header".equals(name)) header=group;
            if(fixed==null && (type.contains("PhoneStatusBarView") || type.contains("KeyguardStatusBarView")
                    || "status_bar".equals(name) || "keyguard_header".equals(name)
                    || "keyguard_status_bar".equals(name))) {
                fixed=group;
                location = type.contains("KeyguardStatusBarView") || name.startsWith("keyguard_")
                        ? ColorOsAlerts.KEYGUARD : ColorOsAlerts.HOME;
            }
            if("system_icons".equals(name) || "quick_qs_status_icons".equals(name))
                fallback=group.getParent() instanceof ViewGroup?(ViewGroup)group.getParent():group;
        }
        if(header!=null) return new Surface(header,true);
        if(fixed!=null) {
            Surface result = new Surface(fixed,false);
            result.location = location;
            return result;
        }
        return new Surface(fallback!=null?fallback:meter.getParent() instanceof ViewGroup
                ?(ViewGroup)meter.getParent():null,false);
    }

    private void releaseClip(ViewGroup group) {
        held.remove(group);
        ClipState state=CLIPS.get(group);
        if(state==null) return;
        state.owners.remove(this);state.overflow.remove(this);
        if(state.owners.isEmpty()) {
            Rect current=group.getClipBounds();
            if(!same(current,state.writtenClip)) state.nativeClip=copy(current);
            CLIPS.remove(group);
            state.updateFade(group);
            group.setClipChildren(state.children);group.setClipToPadding(state.padding);
            group.setClipBounds(state.nativeClip);
        } else state.apply(group);
    }

    private void releaseMirror(ViewGroup frame) {
        mirrors.remove(frame);
    }

    private static Rect copy(Rect r) { return r==null?null:new Rect(r.left,r.top,r.right,r.bottom); }
    private static boolean same(Rect a,Rect b) {
        return a==b || (a!=null && b!=null && a.left==b.left && a.top==b.top && a.right==b.right && a.bottom==b.bottom);
    }

    void release() {
        batteryOffset.clear();
        stripOffset.clear();
        offsetX = offsetY = 0f;
        for(ViewGroup frame:mirrors.toArray(new ViewGroup[0])) releaseMirror(frame);
        for(ViewGroup group:heights.toArray(new ViewGroup[0])) releaseHeight(group);
        for(ViewGroup group:held.toArray(new ViewGroup[0])) releaseClip(group);
    }
}
