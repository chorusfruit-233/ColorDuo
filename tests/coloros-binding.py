#!/usr/bin/env python3
"""Run production binder transactions/interceptors, observing every intermediate write."""
from pathlib import Path
import re
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
hooks = (ROOT / 'app/src/main/java/io/github/yixing233/hyperduo/ColorOsHooks.java').read_text()
names = ['writeDrawable', 'afterDrawable', 'readDrawable', 'writeScaleType', 'writeVisibility',
         'writeLayoutParams', 'readLayoutParams', 'drawMirror', 'afterMirror', 'beginNative', 'finishNative']
methods = []
for name in names:
    match = re.search(r'    private static void ' + name + r'\(.*?^    \}', hooks, re.M | re.S)
    assert match, name
    methods.append(re.sub(r'(private static void \w+\([^)]*\)) \{', r'\1 throws Throwable {', match.group()))
    if name != 'beginNative':
        assert 'ColorOsHooks::' + name in hooks, 'Production callback must be registered'
for name in ['NativeCall', 'MirrorCall']:
    match = re.search(r'    private static final class ' + name + r' \{.*?^    \}', hooks, re.M | re.S)
    assert match, name
    methods.append(match.group())
# Keep the existing observable transaction scenes, dispatching the production before/after methods.
methods.append("""
    static Object invoke(XposedInterface.Chain chain, HookRuntime.Step before, HookRuntime.Step after) throws Throwable {
        HookRuntime.Call call = new HookRuntime.Call(null, chain.object, chain.args);
        if (before != null) before.run(call);
        if (!call.returnEarly) {
            try { call.result = chain.action.run(call.args); }
            catch (Throwable error) { call.throwable = error; }
        }
        if (after != null) after.run(call);
        if (call.throwable != null) throw call.throwable;
        return call.result;
    }
    static Object nativeUpdate(Host host, XposedInterface.Chain chain) throws Throwable {
        return invoke(chain, call -> beginNative(host, call), BindingTest::finishNative);
    }
""")
for name in ['writeDrawable', 'readDrawable', 'writeScaleType', 'writeVisibility',
             'writeLayoutParams', 'readLayoutParams', 'drawMirror']:
    after = 'BindingTest::afterDrawable' if name == 'writeDrawable' else ('BindingTest::afterMirror' if name == 'drawMirror' else 'null')
    methods.append(f"static Object {name}(XposedInterface.Chain chain) throws Throwable {{"
                   f"return invoke(chain, BindingTest::{name}, {after});}}")

harness = r'''
package io.github.yixing233.hyperduo;
import java.util.*;
class BindingTest {
    static int checks;
    static void check(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
    interface Action {Object run(Object[] args) throws Throwable;}
    static class XposedInterface {
        static class Chain {
            final Object object;final Object[] args;final Action action;
            Chain(Object o,Action a,Object... arguments){object=o;action=a;args=arguments;}
            Object getThisObject(){return object;}
            Object getArg(int i){return args[i];}
            Object proceed() throws Throwable{return action.run(args);}
            Object proceed(Object[] replacement) throws Throwable{return action.run(replacement);}
        }
    }
    static class Drawable { }
    static class View {
        static final int VISIBLE=0,GONE=8;
        int visibility=VISIBLE;
        ViewGroup.LayoutParams params=new LinearLayout.LayoutParams(18,16);
        void setVisibility(int v) throws Throwable {
            writeVisibility(new XposedInterface.Chain(this,a->{visibility=(Integer)a[0];return null;},v));
        }
        ViewGroup.LayoutParams getLayoutParams() throws Throwable {
            return (ViewGroup.LayoutParams)readLayoutParams(new XposedInterface.Chain(this,a->params));
        }
        void setLayoutParams(ViewGroup.LayoutParams v) throws Throwable {
            writeLayoutParams(new XposedInterface.Chain(this,a->{params=(ViewGroup.LayoutParams)a[0];return null;},v));
        }
    }
    static class ViewGroup extends View {
        ImageView child;
        static class LayoutParams {int width,height;LayoutParams(int w,int h){width=w;height=h;}}
    }
    static class LinearLayout {
        static class LayoutParams extends ViewGroup.LayoutParams {
            int gravity;
            LayoutParams(int w,int h){super(w,h);}
            LayoutParams(LayoutParams p){super(p.width,p.height);}
        }
    }
    static class ImageView extends View {
        enum ScaleType {CENTER,FIT_XY}
        Drawable drawable=new Drawable();ScaleType scale=ScaleType.CENTER;
        Drawable getDrawable() throws Throwable {
            return (Drawable)readDrawable(new XposedInterface.Chain(this,a->drawable));
        }
        void setImageDrawable(Drawable d) throws Throwable {
            writeDrawable(new XposedInterface.Chain(this,a->{drawable=(Drawable)a[0];return null;},d));
        }
        void setScaleType(ScaleType s) throws Throwable {
            writeScaleType(new XposedInterface.Chain(this,a->{scale=(ScaleType)a[0];return null;},s));
        }
    }
    static class Canvas {
        float y,old;int saves;
        int save(){old=y;return ++saves;}
        void translate(float x,float dy){y+=dy;}
        void restoreToCount(int save){y=old;}
    }
    static class TrioConfig {
        static final TrioConfig settings=new TrioConfig();
        static TrioConfig get(){return settings;}
        boolean shadeNative;
        static boolean debug;static boolean debugLog(){return debug;}
    }
    static int projectShade(ViewGroup frame,Canvas canvas){
        int save=canvas.save();
        canvas.translate(0,5);
        return save;
    }
    static class ColorOsDiagnostics {
        static ViewGroup current;
        static ViewGroup enterMirror(ViewGroup frame){ViewGroup previous=current;current=frame;return previous;}
        static void leaveMirror(ViewGroup previous){current=previous;}
    }
    static class ColorOsSizing {
        static ViewGroup.LayoutParams retainLayoutParams(View view,ViewGroup.LayoutParams params){return params;}
    }
    static final Map<View,Host> owners=new IdentityHashMap<>();
    static Host childOwner(View v){return owners.get(v);}
    static class Host {
        final ViewGroup meter=new ViewGroup();
        ImageView image;
        final View nativeIcon=new View();
        final Drawable glyph=new Drawable();
        Drawable nativeDrawable;
        LinearLayout.LayoutParams nativeParams;
        ImageView.ScaleType nativeScaleType;
        final Map<View,Integer> nativeVisibility=new IdentityHashMap<>(),visibilityOverrides=new IdentityHashMap<>();
        int nativeDepth,ownedWidth=50,ownedHeight=20,captures,restores;
        boolean active,nativeHeader,moduleWriting,enabled=true,failed;
        Host() throws Throwable {meter.child=new ImageView();capture();apply();}
        View find(String id){return meter.child;}
        void capture() throws Throwable {
            captures++;image=meter.child;if(image==null)return;
            nativeDrawable=image.getDrawable();nativeParams=new LinearLayout.LayoutParams((LinearLayout.LayoutParams)image.params);
            nativeScaleType=image.scale;owners.put(image,this);owners.put(nativeIcon,this);
            nativeVisibility.put(image,image.visibility);nativeVisibility.put(nativeIcon,nativeIcon.visibility);
        }
        void apply() throws Throwable {
            if(nativeDepth!=0)return;
            if(!enabled||failed){restoreBattery();return;}
            if(image==null)return;
            moduleWriting=true;
            try {
                active=true;image.setImageDrawable(glyph);image.setScaleType(ImageView.ScaleType.FIT_XY);
                image.setLayoutParams(new LinearLayout.LayoutParams(ownedWidth,ownedHeight));
                visibilityOverrides.put(image,View.VISIBLE);visibilityOverrides.put(nativeIcon,View.GONE);
                image.setVisibility(View.VISIBLE);nativeIcon.setVisibility(View.GONE);
            }finally{moduleWriting=false;}
        }
        void enforceImageSize() throws Throwable {
            moduleWriting=true;
            try {image.setLayoutParams(new LinearLayout.LayoutParams(ownedWidth,ownedHeight));}
            finally{moduleWriting=false;}
        }
        void restoreBattery() throws Throwable {
            restores++;moduleWriting=true;
            try {
                if(active&&image!=null){image.setImageDrawable(nativeDrawable);image.setScaleType(nativeScaleType);
                    image.setLayoutParams(new LinearLayout.LayoutParams(nativeParams));
                    for(var e:nativeVisibility.entrySet())e.getKey().setVisibility(e.getValue());}
                active=false;
            }finally{moduleWriting=false;}
        }
        void fail(Throwable error) throws Throwable {failed=true;restoreBattery();}
    }
    @METHODS@
    static void visible(Host h){
        check(h.active&&h.image.drawable==h.glyph,"owned drawable must stay installed throughout binder updates");
        check(h.nativeIcon.visibility==View.GONE,"native icons must never become visible between writes");
        check(h.image.params.width==h.ownedWidth&&h.image.params.height==h.ownedHeight,"native dimensions must not reach the displayed view");
    }
    public static void main(String[] ignored) throws Throwable {
        Host h=new Host();int captures=h.captures,restores=h.restores;
        Drawable next=new Drawable();
        nativeUpdate(h,new XposedInterface.Chain(h.meter,args->{
            visible(h);
            check(h.image.getDrawable()==h.nativeDrawable,"vendor code sees the native drawable for safe type casts");
            ViewGroup.LayoutParams editable=h.image.getLayoutParams();editable.width=31;editable.height=17;
            visible(h);
            h.image.setLayoutParams(editable);visible(h);
            h.image.setImageDrawable(next);visible(h);
            check(h.image.getDrawable()==next,"native drawable shadow follows the newest battery state");
            h.nativeIcon.setVisibility(View.VISIBLE);visible(h);
            h.image.setScaleType(ImageView.ScaleType.CENTER);visible(h);
            nativeUpdate(h,new XposedInterface.Chain(h.meter,nested->{visible(h);return null;}));
            check(h.nativeDepth==1,"nested binder preserves outer transaction");
            return null;
        }));
        check(h.captures==captures&&h.restores==restores,"ordinary battery updates never restore or recapture native UI");
        check(h.nativeDepth==0&&h.image.getDrawable()==h.glyph,"outside vendor binding reads remain normal");
        h.enabled=false;h.apply();
        check(h.image.drawable==next&&h.image.params.width==31&&h.image.params.height==17,"disable restores the latest native drawable and dimensions");
        check(h.nativeIcon.visibility==View.VISIBLE,"disable restores the latest native visibility");
        h.enabled=true;h.apply();
        try {nativeUpdate(h,new XposedInterface.Chain(h.meter,a->{visible(h);throw new IllegalStateException("vendor");}));
            throw new AssertionError("vendor exception was swallowed");}
        catch(IllegalStateException expected){check(h.nativeDepth==0,"failed vendor call unwinds depth");}
        ImageView previous=h.image,replacement=new ImageView();Drawable replacementNative=replacement.drawable;
        nativeUpdate(h,new XposedInterface.Chain(h.meter,a->{h.meter.child=replacement;return null;}));
        check(h.image==replacement&&replacement.drawable==h.glyph,"real view replacement captures and reclaims the new child");
        check(previous.drawable==next,"replaced child releases the owned drawable");
        h.enabled=false;h.apply();check(replacement.drawable==replacementNative,"new child retains its own restoration snapshot");
        ImageView other=new ImageView();Drawable otherNative=new Drawable();other.setImageDrawable(otherNative);
        check(other.drawable==otherNative,"unowned image views are untouched");
        Host qs=new Host();
        qs.nativeHeader=true;qs.visibilityOverrides.clear();
        Drawable current=new Drawable();
        qs.image.setImageDrawable(current);qs.image.setScaleType(ImageView.ScaleType.CENTER);
        qs.image.setLayoutParams(new LinearLayout.LayoutParams(37,15));
        qs.nativeIcon.setVisibility(View.VISIBLE);
        check(qs.image.drawable==current&&qs.image.scale==ImageView.ScaleType.CENTER,"system owns the QS battery drawable");
        check(qs.image.params.width==37&&qs.image.params.height==15,"system owns the QS battery dimensions");
        check(qs.nativeIcon.visibility==View.VISIBLE,"system controls QS percentage visibility");
        ViewGroup mirror=new ViewGroup();
        Canvas canvas=new Canvas();canvas.y=3;Object expectedResult=new Object();
        Object mirrorResult=drawMirror(new XposedInterface.Chain(mirror,a->{
            check(canvas.y==3,"native replay keeps its original vertical position at handoff");return expectedResult;
        },canvas));
        check(mirrorResult==expectedResult && canvas.y==3,"native replay preserves return values and the canvas transform");
        check(canvas.saves==0,"overflow clipping does not add a canvas inset or save layer");
        try {drawMirror(new XposedInterface.Chain(mirror,a->{throw new IllegalArgumentException("draw");},canvas));
            throw new AssertionError("native draw failure was swallowed");}
        catch(IllegalArgumentException expected){check(canvas.y==3,"failed native replay leaves the canvas transform untouched");}
        TrioConfig.debug=true;ViewGroup previousMirror=new ViewGroup();ColorOsDiagnostics.current=previousMirror;
        drawMirror(new XposedInterface.Chain(mirror,a->{
            check(ColorOsDiagnostics.current==mirror,"native replay keeps its diagnostic source context");
            check(canvas.y==3 && canvas.saves==0,"diagnostic replay does not change animation geometry");return null;
        },canvas));
        check(ColorOsDiagnostics.current==previousMirror,"nested diagnostic source context is restored");
        try {drawMirror(new XposedInterface.Chain(mirror,a->{throw new IllegalStateException("audit");},canvas));}
        catch(IllegalStateException expected){check(ColorOsDiagnostics.current==previousMirror,"failed native draw restores diagnostic source context");}
        TrioConfig.settings.shadeNative=true;
        try {drawMirror(new XposedInterface.Chain(mirror,a->{
            check(canvas.y==8,"the original replay receives the projected clip");
            throw new IllegalStateException("replay");
        },canvas));throw new AssertionError("draw must propagate");}
        catch(IllegalStateException expected){
            check(canvas.y==3 && ColorOsDiagnostics.current==previousMirror,
                    "the projection and trace unwind even if a native replay fails");
        }
        TrioConfig.debug=false;
        System.out.println("Stable native binder transactions passed: "+checks+" checks");
    }
}
'''.replace('@METHODS@', '\n'.join(methods))
with tempfile.TemporaryDirectory(prefix='colorduo-binding-') as tmp:
    source = Path(tmp) / 'BindingTest.java'
    source.write_text(harness, encoding='utf-8')
    subprocess.run(['javac', '-encoding', 'UTF-8', '-d', str(source.parent), str(ROOT/'tests/shims/android/view/Gravity.java'), str(ROOT/'tests/shims/android/content/SharedPreferences.java'), str(ROOT/'app/src/main/java/io/github/yixing233/hyperduo/HookRuntime.java'), str(source)], check=True)
    subprocess.run(['java', '-cp', str(source.parent), 'io.github.yixing233.hyperduo.'+source.stem], check=True)
