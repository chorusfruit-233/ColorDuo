#!/usr/bin/env python3
"""Execute the real Host activation/restoration methods with independent native view fixtures."""
from pathlib import Path
import argparse
import re
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "app/src/main/java/io/github/yixing233/hyperduo"
parser = argparse.ArgumentParser()
parser.add_argument("--hooks-source", type=Path, default=SOURCE / "ColorOsHooks.java")
hooks = parser.parse_args().hooks_source.read_text()


def method(name):
    match = re.search(rf"^        void {name}\([^\n]*\) \{{.*?^        \}}", hooks, re.M | re.S)
    if not match:
        raise RuntimeError(f"Production Host method missing: {name}")
    return match.group()


methods = "\n".join(method(name) for name in ("applyInternal", "resize", "restoreBatteryInternal", "clearShadeMotion", "syncExtra"))
render_snapshot=(SOURCE / "TrioRenderState.java").read_text()
render_snapshot=render_snapshot[render_snapshot.index("final class TrioRenderState"):].replace("final class TrioRenderState", "static final class TrioRenderState",1).replace("TrioState", "State")
harness = r'''
package io.github.yixing233.hyperduo;
import java.util.*;
import java.lang.ref.WeakReference;

public final class ColorOsHostTest {
    static class Drawable { }
    interface ViewParent { }
    static class View implements ViewParent {
        static final int VISIBLE=0, GONE=8;
        int visibility=VISIBLE;String id="";
        boolean attached=true;
        int invalidations;
        int getWindowVisibility(){return visibility;}
        boolean isShown(){return visibility==VISIBLE && (parent==null || parent.isShown());}
        void invalidate(){invalidations++;}
        Runnable frame,timeout;
        void postOnAnimation(Runnable action){
            check(frame==null, "only one pending frame per meter");
            frame=action;
        }
        void postDelayed(Runnable action,long delay){
            check(timeout==null&&delay==500L,"single upstream close timeout");
            timeout=action;
        }
        void removeCallbacks(Runnable action){
            if(frame==action)frame=null;
            if(timeout==action)timeout=null;
        }
        void step(long elapsed){
            SystemClock.now+=elapsed;
            check(frame!=null, "expected a scheduled animation frame");
            Runnable action=frame;frame=null;action.run();
        }
        View parent;
        ViewGroup.LayoutParams params=new LinearLayout.LayoutParams(18,16);
        final Resources resources=new Resources();
        int getVisibility(){return visibility;}
        void setVisibility(int value){visibility=value;}
        boolean isAttachedToWindow(){return attached;}
        Resources getResources(){return resources;}
        Object getContext(){return this;}
        View getParent(){return parent;}
        ViewGroup.LayoutParams getLayoutParams(){return params;}
        void setLayoutParams(ViewGroup.LayoutParams value){params=value;}
    }
    static class Resources { final Metrics metrics=new Metrics(); Metrics getDisplayMetrics(){return metrics;} }
    static class Metrics { float density=1; }
    static class ViewGroup extends View {
        static class LayoutParams {
            static final int WRAP_CONTENT=-2, MATCH_PARENT=-1;
            int width,height;
            LayoutParams(int w,int h){width=w;height=h;}
        }
        final List<View> children=new ArrayList<>();
        int indexOfChild(View v){return children.indexOf(v);}
        void removeView(View view){children.remove(view);view.parent=null;}
        void addView(View view,int at,LayoutParams p){view.parent=this;view.params=p;children.add(at,view);}
    }
    static class LinearLayout extends ViewGroup {
        static class LayoutParams extends ViewGroup.LayoutParams {
            int gravity;
            LayoutParams(int w,int h){super(w,h);}
            LayoutParams(LayoutParams p){this(p.width,p.height);}
        }
    }
    static class ImageView extends View {
        enum ScaleType { CENTER, FIT_XY }
        Drawable drawable=new Drawable();
        ScaleType scale=ScaleType.CENTER;
        Drawable getDrawable(){return drawable;}
        void setImageDrawable(Drawable value){drawable=value;}
        void setScaleType(ScaleType value){scale=value;}
    }
    static class Motion {float amount;void reset(){amount=0;}}
    static class Glyph extends Drawable {final Motion motion=new Motion(); void invalidateSelf(){} }
    enum ChargeSpeed {NORMAL,QUICK,FLASH,SUPER}
    static class DuoPolicy {enum Radio {UNKNOWN,AVAILABLE}}
    static class Doze {boolean asleep;boolean allowsAnimation(View image){return !asleep;}}
    static class ColorOsReload {static boolean retiring;}
    static class SystemClock {static long now;static long uptimeMillis(){return now;}}
    static class ValueAnimator {static boolean enabled=true;static boolean areAnimatorsEnabled(){return enabled;}}
    static final Doze doze=new Doze();
    static class State {
        int level=65,wifiLevel=3,mobileLevel=4,dataSlot;
        boolean wifiPresent=true,clock,charging=true,chargingPaused,quickCharging,powerSave,low;
        int[] slotLevels={4,2};ChargeSpeed chargingSpeed=ChargeSpeed.NORMAL;DuoPolicy.Radio mobileService=DuoPolicy.Radio.AVAILABLE;
        String mobileType="5G",wifiStandard="6";static String sClockText="12:00";static int sMemoryPercent=50;
        int foreground(){return 0xffffffff;}
    }
@RENDER_SNAPSHOT@

    static class TrioRenderer {
        static class Ownership {boolean value,bolt,clock;}
        static Ownership ownership(State state,TrioAppearance appearance){
            Ownership result=new Ownership();result.clock=state.clock;result.bolt=appearance.hideBolt;
            result.value=true;return result;
        }
    }
    static class Config { boolean enabled=true,shadeDetails=true,shadeNative=true; int glyphScale=100; }
    static class TrioConfig {
        static Config config=new Config();
        static TrioAppearance appearance=new TrioAppearance();
        static boolean debugLog(){return false;}
        static Config get(){return config;}
        static TrioAppearance appearance(){return appearance;}
    }
    static class TrioAppearance {
        TrioAppearance controlCenter=this;
        boolean nativeHeader,independentReadings;
        boolean capsule,ring=true,hideBolt;
        int splitMode;
        int signalIconScale=100;
        boolean drawsSimPair(){return false;}
        int capsuleLength=100;
        boolean handsBackPercentage(){return false;}
        boolean hidesNativeBolt(){return hideBolt;}
        boolean hidesStatusClock(){return false;}
    }
    static class TrioSizing {
        static class Metrics {
            int width,height;float scale=1,effectivePercent=100;boolean limited;
            Metrics(int width,int height){this.width=width;this.height=height;}
        }
    }
    static class ColorOsSizing {
        static final Map<ViewGroup,View> sources=new IdentityHashMap<>();
        static Set<ViewGroup> trackedMirrors(){return sources.keySet();}
        static View mirrorSource(ViewGroup frame){return frame.attached?sources.get(frame):null;}
        boolean released;
        TrioSizing.Metrics measure(ViewGroup meter,View image,TrioAppearance a,boolean outside){
            released=false;
            return new TrioSizing.Metrics(a.splitMode==1?40:24,20);
        }
        void placeReadings(View meter, View extra){}
        void release(){released=true;}
    }
    static class TrioGeometry {
        static class SplitRing { SplitRing(TrioAppearance a){} float width(){return 240;} float height(){return 120;} }
        static void setCapsuleLength(int v){}
        static int capHostHeightPx(int v){return v;}
        static int capHostWidthPx(int v){return v*3;}
    }
    static class TrioState { boolean charging=true,chargingPaused;
        static String sClockText="12:34";

    }
    static class TrioHooks {
        static final int LOG_INFO=4,LOG_WARN=5;
        static void log(int level,String note){}
    }
    static class ColorOsReadings extends View {
        ColorOsReadings(Object context,State state){}
        TrioAppearance last;
        void update(TrioAppearance appearance){last=appearance;setVisibility(VISIBLE);}
    }
    static final Map<Integer,Object> MOBILES=new HashMap<>();
    static Object wifiFlow=new Object();
    static final ColorOsLayout.Tree<View> VIEW_TREE=new ColorOsLayout.Tree<>() {
        public View parent(View view){return view.parent;}
        public String id(View view){return view.id;}
        public int childCount(View view){return view instanceof ViewGroup?((ViewGroup)view).children.size():0;}
        public View childAt(View view,int index){return ((ViewGroup)view).children.get(index);}
        public boolean isIconContainer(View view){return false;}
    };
    static String resourceName(View view){return "fixture";}
    static class BatteryPresence {static int refreshes;static void refreshNow(){refreshes++;}}
    static int hostEvents;
    static void invalidateHosts(){hostEvents++;}
    static final Map<View,WeakReference<Host>> HOSTS=new HashMap<>();
    static class Canvas {float position;View image;View meter;}
    static class ColorOsShadeColors {
        boolean active;
        void update(TrioAppearance a, State state, ImageView image, View progress, View charge){active=true;}
        void clear(){active=false;}
    }
    static class ColorOsShade {
        ColorOsShade(State state){}
        int project(Canvas canvas,ViewGroup frame,View source,View image,View phoneStrip,float scale,ViewGroup meter,
                    View readings,View icon,View content,float p){
            canvas.position=p;canvas.image=image;canvas.meter=meter;
            return 1;
        }
    }
    static ViewGroup addMirror(View panel,String parent,View root){
        ViewGroup frame=new ViewGroup();frame.parent=new View();frame.parent.id=parent;frame.parent.parent=panel;
        ColorOsSizing.sources.put(frame,root);
        return frame;
    }
@EXPANSION@
    static class MAIN {static void post(Runnable r){r.run();}}
    static void start(Object context){}
    static class Host {
        final ViewGroup meter=new LinearLayout();
        final State state=new State();
        final Glyph glyph=new Glyph();
        final ImageView image=new ImageView();
        final Drawable nativeDrawable=image.drawable;
        final LinearLayout.LayoutParams nativeParams=new LinearLayout.LayoutParams(18,16);
        final ImageView.ScaleType nativeScaleType=ImageView.ScaleType.CENTER;
        final Map<View,Integer> nativeVisibility=new IdentityHashMap<>();
        final Map<View,Integer> visibilityOverrides=new IdentityHashMap<>();
        final Map<String,Boolean> namedHidden=new HashMap<>();
        ColorOsReadings extra;
        View clockContainer=new View();
        int nativeDepth,ownedWidth,ownedHeight;
        float ownedScale;
        TrioRenderState lastPaint;
        final ColorOsSizing sizing=new ColorOsSizing();
        String lastSizeNote;
        boolean active,nativeHeader,failed,logged,moduleWriting;
        View controlHeader;
        boolean pagerProgress;
        float expansion=Float.NaN;
        ShadeMotion shadeMotion;
        ColorOsShade transition;
        final ColorOsShadeColors shadeColors=new ColorOsShadeColors();
        View find(String name){return null;}
        final boolean main;
        Host(boolean main,boolean constraintParent){
            this.main=main;
            ViewGroup parent=constraintParent?new ViewGroup():new LinearLayout();
            parent.addView(meter,0,new LinearLayout.LayoutParams(-2,-1));
            meter.addView(image,0,new LinearLayout.LayoutParams(18,16));
            nativeVisibility.put(image,View.VISIBLE);
            nativeVisibility.put(clockContainer,View.VISIBLE);
        }
        // Retained in the fixture so re-introducing the old main-only predicate fails QS/keyguard tests.
        boolean primaryBar(){return main;}
        void capture(){}
        void readState(){}
        void hide(String name,boolean hidden){namedHidden.put(name,hidden);}
        void hide(View view,boolean hidden){if(view!=null)view.setVisibility(hidden?View.GONE:nativeVisibility.get(view));}
        void syncSlots(TrioAppearance appearance,TrioRenderer.Ownership drawn){}
        void restore(){restoreBatteryInternal();}

@METHODS@
    }
    static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    static void timing() {
        View a=new View(), b=new View();
        ShadeMotion opening=new ShadeMotion(a,Float.NaN), other=new ShadeMotion(b,0f);
        opening.moveTo(1);
        check(opening.drawPosition()==0 && a.frame!=null, "a fast expansion preserves the first glyph frame");
        a.step(16);
        check(opening.drawPosition()==16f/215f, "opening frame uses upstream speed");
        other.moveTo(.6f);
        check(other.drawPosition()==0 && a.frame!=null, "meters own independent positions and callbacks");
        a.step(160);
        check(Math.abs(opening.drawPosition()-56f/215f)<.00001f, "cold frame bounded to 40 ms");
        opening.moveTo(0);
        a.step(15);
        check(Math.abs(opening.drawPosition()-(56f/215f-.1f))<.00001f, "reversal immediately changes speed");
        opening.moveTo(.8f);
        check(a.timeout==null, "reopening cancels the pending timeout");
        a.step(450);
        check(opening.drawPosition()==.8f && a.frame==null, "stalled animation catches up and stops");
        SystemClock.now+=5000;
        opening.moveTo(1);
        check(opening.drawPosition()<1 && opening.drawPosition()>.8f, "holding does not skip the next motion");
        a.step(16);
        check(Float.isNaN(opening.drawPosition()) && a.frame==null, "full expansion leaves native drawing alone");
        opening.moveTo(0);
        check(opening.drawPosition()==1 && a.frame!=null,"preserve the first closing frame");
        a.step(15);
        check(Math.abs(opening.drawPosition()-.9f)<.00001f,"closing rate");
        for(int i=0;i<10 && a.frame!=null;i++)a.step(15);
        check(opening.drawPosition()==0 && a.frame==null && a.timeout!=null, "settle without a native flash");
        a.timeout.run();
        check(Float.isNaN(opening.drawPosition())&&a.timeout==null,"idle endpoint releases the layer");
        doze.asleep=true;b.step(16);
        check(b.frame==null&&Float.isNaN(other.drawPosition()), "AOD cancels a pending frame");
        doze.asleep=false;ValueAnimator.enabled=false;
        opening.moveTo(.7f);
        check(a.frame==null&&Float.isNaN(opening.drawPosition()),"system animations disabled");
        ValueAnimator.enabled=true;opening.moveTo(.2f);
        a.attached=false;a.step(16);
        check(a.frame==null&&Float.isNaN(opening.drawPosition()),"detached meter stops");
    }
    public static void main(String[] args){
        timing();
        Host main=new Host(true,false);
        Host keyguard=new Host(false,false);
        Host notification=new Host(false,true);
        Host controls=new Host(false,true);
        for(Host host:List.of(main,keyguard,notification,controls)){
            host.applyInternal();
            check(host.active&&host.image.drawable==host.glyph,"all four contexts must display the shared glyph");
            check(host.extra!=null,"every supported context mounts its readouts");
        }
        check(Boolean.FALSE.equals(main.namedHidden.get("battery_charge_icon"))
                &&!main.namedHidden.containsKey("battery_charge_reverse"),
                "handed-back charging and wireless reverse indicators retain native control");
        main.state.charging=false;
        main.applyInternal();
        check(Boolean.FALSE.equals(main.namedHidden.get("battery_charge_icon"))
                &&!main.namedHidden.containsKey("battery_charge_reverse"),
                "native handoff does not override unplugged, full or wireless reverse states");
        main.state.charging=true;
        TrioConfig.appearance.hideBolt=true;
        main.applyInternal();
        check(Boolean.TRUE.equals(main.namedHidden.get("battery_charge_icon"))
                &&!main.namedHidden.containsKey("battery_charge_reverse"),
                "owning the charging bolt never suppresses wireless power sharing");
        TrioConfig.appearance.hideBolt=false;
        check(main.extra.parent==main.meter.parent,"standard rows reserve a sibling strip");
        check(keyguard.extra.parent==keyguard.meter.parent,"keyguard owns its own strip");
        check(notification.extra.parent==notification.meter,"notification ConstraintLayout reserves inside its meter");
        check(controls.extra.parent==controls.meter,"control-panel ConstraintLayout reserves inside its meter");
        TrioConfig.appearance.splitMode=1;
        main.applyInternal();
        check(main.image.params.width==40,"split geometry reserves additional native row width");
        TrioConfig.appearance.splitMode=0;
        main.applyInternal();
        check(main.image.params.width==24,"classic geometry returns to original row width");
        main.state.clock=true;
        main.applyInternal();
        check(main.clockContainer.visibility==View.GONE,"a frame that draws time hides the native clock");
        main.state.clock=false;
        main.applyInternal();
        check(main.clockContainer.visibility==View.VISIBLE,"a fallback change hands time back immediately");
        main.state.clock=true;
        main.applyInternal();
        keyguard.state.level=-1;
        keyguard.applyInternal();
        check(!keyguard.active&&keyguard.image.drawable==keyguard.nativeDrawable,"unknown battery restores only that host");
        check(main.active&&controls.active,"one host's restoration must not disable other contexts");
        controls.meter.attached=false;
        controls.applyInternal();
        check(!controls.active&&controls.image.drawable==controls.nativeDrawable,"detached host restores native drawing");
        check(controls.image.params.width==18&&controls.image.params.height==16,"native dimensions are restored");
        check(controls.image.scale==ImageView.ScaleType.CENTER,"native scale type is restored");
        check(controls.sizing.released,"detached hosts release ancestor clipping");
        controls.meter.attached=true;
        controls.applyInternal();
        check(controls.active,"reattached control panel reclaims its own glyph");
        // Both panels inflate quick_status_bar_expanded_header, with different ancestors.
        for (Host h : List.of(controls, notification)) {
            View row=h.meter.parent;
            row.id="quick_qs_status_icons";row.parent=new View();row.parent.id="header";
            row.parent.parent=new View();
            row.parent.parent.id=h==controls?"quick_settings_container":"simple_qs_footer";
        }
        TrioAppearance panel=new TrioAppearance();
        panel.independentReadings=true;
        TrioConfig.appearance.controlCenter=panel;
        keyguard.state.level=62;
        for(Host h:List.of(main,keyguard,notification,controls)){
            h.applyInternal();
            check(h.extra.last==(h==controls ? panel : TrioConfig.appearance), "readings remain local to the panel");
            check(h.image.drawable==h.glyph,"custom readings do not change the battery");
        }
        View header=controls.controlHeader;
        HOSTS.put(controls.meter,new WeakReference<>(controls));
        HOSTS.put(notification.meter,new WeakReference<>(notification));
        check(controlCenterVisible(), "a shown QS header works without a progress event");
        expansionChanged(header,0,false);
        int baseline=BatteryPresence.refreshes;
        expansionChanged(notification.meter.parent.parent,.55f,false);
        expansionChanged(header,Float.NaN,false);
        check(!controlCenterVisible() && controls.expansion==0,"ignore wrong instance and invalid progress");
        expansionChanged(header,.2f,false);expansionChanged(header,.7f,false);expansionChanged(header,.4f,false);
        check(controlCenterVisible() && BatteryPresence.refreshes==baseline+1,"only opening triggers a sample");
        expansionChanged(header,0,false);
        check(!controlCenterVisible() && BatteryPresence.refreshes==baseline+2,"closing stops demand");
        panel.nativeHeader=true;
        for(Host h:List.of(main,keyguard,notification,controls))h.applyInternal();
        check(controls.nativeHeader&&controls.image.drawable==controls.nativeDrawable,"header returns actual native battery");
        check(controls.shadeColors.active && !main.shadeColors.active && !notification.shadeColors.active
                && !keyguard.shadeColors.active, "only the native QS battery receives panel colors");
        check(controls.image.params.width==18&&controls.sizing.released&&controls.extra.visibility==View.VISIBLE,
                "native battery releases size ownership and retains readings");
        check(notification.image.drawable==notification.glyph&&main.image.drawable==main.glyph
                &&keyguard.image.drawable==keyguard.glyph,"other surfaces keep their glyph");
        expansionChanged(header,.4f,false);expansionChanged(header,.4f,false);expansionChanged(header,.35f,false);
        check(hostEvents==1 && controls.meter.invalidations==1, "coalesce progress until the next frame");
        controls.meter.step(16);
        check(controls.shadeMotion.drawPosition()==16f/215f && hostEvents==1,
                "the combined header advances without redundant IPC");
        expansionChanged(header,-.25f,false);
        check(!controlCenterVisible() && hostEvents==2, "overscroll clamps to closed");
        controls.meter.parent.parent.parent.id="simple_qs_footer";controls.applyInternal();
        check(!controls.nativeHeader&&controls.image.drawable==controls.glyph,"reparenting releases header ownership");
        check(!controls.shadeColors.active, "returning the battery releases all color overrides");
        check(controls.shadeMotion==null&&controls.meter.frame==null&&controls.meter.timeout==null,
                "reparenting cancels old animation and timeout");
        // On a separate QS page OplusQSRootView has no id. Both it and the
        // notification page are children of the same OplusPanelViewPager.
        View pager=new View(),qsPage=new View(),area=new View();
        pager.id="panel_view_pager";qsPage.parent=pager;
        area.id="qs_container_area_layout";area.parent=qsPage;
        header.parent.id="qs_status_bar_container_layout";header.parent.parent=area;
        notification.meter.parent.parent.parent.parent=pager;
        controls.applyInternal();
        check(controls.nativeHeader&&controls.image.drawable==controls.nativeDrawable
                &&controls.extra.last==panel,"separate QS panel receives the native battery and independent readings");
        expansionChanged(new View(),.5f,true);
        check(Float.isNaN(controls.expansion),"another display cannot drive this panel");
        expansionChanged(qsPage,0,true);
        HOSTS.put(main.meter,new WeakReference<>(main));
        View root=main.meter.parent;
        ViewGroup frame=addMirror(area,"qs_fake_statusicon_container",root);
        ViewGroup otherPanel=addMirror(new View(),"qs_fake_statusicon_container",root);
        ViewGroup simple=addMirror(area,"simple_qs_fake_statusbar_icons_container",root);
        ViewGroup lock=addMirror(area,"qs_keyguard_fake_statusicon_container",root);
        Canvas c=new Canvas();
        check(projectShade(frame,c)==-1,"do not change the resting mirror");
        expansionChanged(qsPage,.08f,true);
        check(frame.invalidations==1 && simple.invalidations==0 && lock.invalidations==0,
                "wake the cached QS frame at the first positive progress");
        controls.meter.step(16);
        check(projectShade(frame,c)==1 && c.position==16f/215f && c.image==main.image && c.meter==controls.meter,
                "before header fade-in the replay already shows the real QS motion");
        check(projectShade(simple,c)==-1 && projectShade(lock,c)==-1 && projectShade(otherPanel,c)==-1,
                "same status source never changes the notification, keyguard or other page replay");
        ColorOsSizing.sources.put(frame,new View());
        check(projectShade(frame,c)==-1,"do not cover a newly rebound source");
        ColorOsSizing.sources.put(frame,root);
        expansionChanged(qsPage,.43f,true);
        expansionChanged(header,0,false);
        check(controlCenterVisible()&&controls.expansion==.43f&&Float.isNaN(notification.expansion),
                "pager progress wins over the reused header but stays on the correct page");
        controls.meter.step(16);
        check(controls.shadeMotion.drawPosition()==32f/215f && projectShade(frame,c)==1
                && c.position==controls.shadeMotion.drawPosition() && frame.invalidations==3,
                "same clock redraws both layers without another expansion callback");
        qsPage.visibility=View.GONE;
        check(!controlCenterVisible(),"hidden QS page stops reading even with stale progress");
        qsPage.visibility=View.VISIBLE;
        expansionChanged(qsPage,.12f,true);
        controls.meter.step(16);
        check(controls.expansion==.12f && projectShade(frame,c)==1 && c.position==.12f,
                "reversing the gesture keeps both layers in sync");
        doze.asleep=true;
        check(projectShade(frame,c)==-1,"never replay a transition during doze");
        doze.asleep=false;
        expansionChanged(qsPage,0,true);
        check(!controlCenterVisible(),"separate QS collapse stops the extra readings");
        panel.nativeHeader=false;controls.applyInternal();
        check(controls.image.drawable==controls.glyph&&controls.extra.last==panel,
                "separate QS supports independent readings with a custom battery");
        header.parent.id="header_container";controls.applyInternal();
        check(projectShade(frame,c)==-1,"a reused header cannot keep the old mirror animated");
        check(controls.extra.last==TrioConfig.appearance && !controls.pagerProgress,
                "returning to the notification page drops the pager binding");
        header.parent.id="quick_settings_container";header.parent.parent=null;
        panel.nativeHeader=true;controls.applyInternal();
        expansionChanged(header,.72f,false);
        check(controls.nativeHeader&&controls.image.drawable==controls.nativeDrawable&&controls.expansion==.72f,
                "returning to the combined panel restores header progress");
        TrioConfig.config.enabled=false;
        for(Host host:List.of(main,keyguard,notification,controls)){
            host.applyInternal();
            check(!host.active&&host.image.drawable==host.nativeDrawable,"master off restores every context");
            check(host.extra.visibility==View.GONE,"master off removes each readout strip");
            check(host.shadeMotion==null&&host.meter.frame==null&&host.meter.timeout==null,
                    "master off cancels all animation callbacks");
            check(host.clockContainer.visibility==View.VISIBLE,"master off restores each original clock state");
        }
        System.out.println("ColorOS production host activation, header mounting and per-instance restoration passed");
    }
}
'''.replace("@METHODS@", methods)
harness=harness.replace("@RENDER_SNAPSHOT@",render_snapshot)
harness=harness.replace("@EXPANSION@",hooks[hooks.index("    private static int projectShade("):hooks.index("    private static void beforeShadeDraw")])
with tempfile.TemporaryDirectory(prefix="colorduo-hosts-") as directory:
    fixture=Path(directory)/"ColorOsHostTest.java"
    fixture.write_text(harness)
    compiler=[shutil.which("javac")] if shutil.which("javac") else ["java","-m","jdk.compiler/com.sun.tools.javac.Main"]
    subprocess.run(compiler+["-encoding","UTF-8","-d",directory,str(SOURCE/"ColorOsLayout.java"),str(SOURCE/"ShadeGeometry.java"),
                             str(ROOT/"tests/ColorOsLayoutTest.java"),str(ROOT/"tests/shims/android/view/Gravity.java"),str(fixture)],check=True)
    for test in ("ColorOsLayoutTest","ColorOsHostTest"):
        subprocess.run(["java","-cp",directory,"io.github.yixing233.hyperduo."+test],check=True)

subprocess.run([sys.executable, str(ROOT / "tests/coloros-watchdog.py")], check=True)
