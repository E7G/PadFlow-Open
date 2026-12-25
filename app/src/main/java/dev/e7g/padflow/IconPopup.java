package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Looper;
import android.os.Process;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.util.List;
import de.robv.android.xposed.XC_MethodHook;
import static de.robv.android.xposed.XposedHelpers.*;

/** A normal Trebuchet shortcut row. Launches only by reusing the original
 * icon's own click handler, never by sending a supplied intent. */
final class IconPopup {
    private static final String HOME="com.android.launcher3.";
    private final IconRequest request=new IconRequest();
    private Class<?> launcher,trust,workspace,app;
    private int rowLayout,groupLayout;
    private ViewGroup building;
    private boolean added;

    void install(ClassLoader loader) {
        launcher=findClass(HOME+"uioverrides.QuickstepLauncher",loader);
        trust=findClass(HOME+"lineage.trust.db.TrustDatabaseHelper",loader);
        workspace=findClass(HOME+"model.data.WorkspaceItemInfo",loader);
        app=findClass(HOME+"model.data.AppInfo",loader);
        Class<?> info=findClass(HOME+"model.data.ItemInfo",loader);
        Class<?> popup=findClass(HOME+"popup.PopupContainerWithArrow",loader);
        Class<?> layouts=findClass(HOME+"R$layout",loader);
        rowLayout=getStaticIntField(layouts,"system_shortcut");
        groupLayout=getStaticIntField(layouts,"system_shortcut_rows_container");

        findAndHookMethod(launcher,"getActivityLaunchOptions",View.class,info,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || !request.take(p.thisObject,p.args[0],p.args[1])) return;
                try {
                    if (!(getObjectField(p.getResult(),"options") instanceof ActivityOptions options)) return;
                    View root=((View)p.args[0]).getRootView();
                    int w=root.getWidth(),h=root.getHeight();
                    float d=root.getResources().getDisplayMetrics().density;
                    int width=DockCrop.taskWidth(w,d),height=DockCrop.taskHeight(h,d);
                    int x=(w-width)/2,y=(h-height)/2;
                    callMethod(options,"setLaunchWindowingMode",5);
                    options.setLaunchBounds(new Rect(x,y,x+width,y+height));
                    request.configured();
                    Log.d("PadFlowIcon","window requested");
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
        });
        Object drawer=getStaticObjectField(findClass(HOME+"LauncherState",loader),"ALL_APPS");
        findAndHookMethod(launcher,"startActivitySafely",View.class,Intent.class,info,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (!request.accepted(p.thisObject,p.args[0],p.args[2],
                        !p.hasThrowable() && p.getResult()!=null)) return;
                try {
                    Object state=callMethod(p.thisObject,"getStateManager");
                    if (callMethod(state,"getState")==drawer &&
                            callMethod(state,"getCurrentStableState")==drawer)
                        callMethod(p.thisObject,"returnToHomescreenAfterFreeformShortcut");
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
        });
        findAndHookMethod(popup,"addSystemShortcuts",List.class,int.class,int.class,new XC_MethodHook(){
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.hasThrowable() || p.thisObject!=building || added ||
                        (int)p.args[1]!=groupLayout || (int)p.args[2]!=rowLayout) return;
                try {
                    if (callMethod(building,"getSystemShortcutContainer") instanceof ViewGroup group)
                        append(group);
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
        });
        findAndHookMethod(popup,"addDeepShortcuts",int.class,float.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (p.thisObject!=building) return;
                try {
                    // Collapsed icon-only headers have no row container.
                    float extra=getFloatField(building,"shortcutHeight");
                    if (!added) {
                        ViewGroup group=(ViewGroup)LayoutInflater.from(building.getContext())
                                .inflate(groupLayout,building,false);
                        append(group);
                        if (added) {
                            building.addView(group);
                            extra+=getIntField(building,"mChildContainerMargin");
                        }
                    }
                    if (added) p.args[1]=(float)p.args[1]+extra;
                } catch (Throwable problem) { ShellEntry.report(problem); }
            }
        });
        // Arm only the synchronous construction of a normal application menu.
        findAndHookMethod(popup,"populateAndShowRows",info,int.class,List.class,new XC_MethodHook(){
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (building!=null || Looper.myLooper()!=Looper.getMainLooper()) return;
                building=(ViewGroup)p.thisObject;
                added=false;
                p.setObjectExtra("PadFlowIcon",Boolean.TRUE);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (p.getObjectExtra("PadFlowIcon")!=null) { building=null; added=false; }
            }
        });
    }

    private void append(ViewGroup group) throws Exception {
        ViewGroup popup=building;
        View icon=(View)callMethod(popup,"getOriginalIcon");
        Object item=callMethod(popup,"getItemInfo");
        if (icon==null || item==null || icon.getTag()!=item) return;
        Object owner=callStaticMethod(launcher.getSuperclass(),"getLauncher",icon.getContext());
        if (!(owner instanceof Activity host) || !launcher.isInstance(owner) ||
                !eligible(host,icon,item)) return;
        View row=LayoutInflater.from(group.getContext()).inflate(rowLayout,group,false);
        TextView label=(TextView)callMethod(row,"getBubbleText");
        View glyph=(View)callMethod(row,"getIconView");
        boolean chinese="zh".equals(row.getResources().getConfiguration().getLocales().get(0).getLanguage());
        String title=chinese ? "小窗打开" : "Open in window";
        label.setText(title);
        float d=row.getResources().getDisplayMetrics().density;
        int color=label.getCurrentTextColor();
        GradientDrawable screen=new GradientDrawable();
        screen.setCornerRadius(3*d);
        screen.setStroke(Math.max(1,Math.round(1.8f*d)),color);
        GradientDrawable window=new GradientDrawable();
        window.setCornerRadius(1.5f*d);
        window.setColor(color);
        LayerDrawable symbol=new LayerDrawable(new GradientDrawable[]{screen,window});
        int inset=Math.round(4*d),half=Math.round(10*d);
        symbol.setLayerInset(0,0,Math.round(2*d),0,Math.round(2*d));
        symbol.setLayerInset(1,half,half,inset,Math.round(6*d));
        glyph.setBackground(symbol);
        // The launcher shortcut row applies a pressed scale to its icon
        // while the popup is closing.  The actual launch is already handled
        // by the original icon, so a second pressed animation only produces
        // a one-frame oversized glyph.
        row.setStateListAnimator(null);
        glyph.setStateListAnimator(null);
        row.setOnClickListener(v->{
            if (!v.isAttachedToWindow() || !v.isShown()) return;
            try {
                if (!(boolean)callMethod(popup,"isOpen") ||
                        callMethod(popup,"getItemInfo")!=item || !eligible(host,icon,item)) return;
                callMethod(popup,"close",false);
                if (icon.getTag()!=item || !icon.isAttachedToWindow() || !request.begin(host,icon,item)) return;
                try {
                    icon.setPressed(false);
                    icon.animate().cancel();
                    icon.setScaleX(1f);
                    icon.setScaleY(1f);
                    icon.performClick();
                }
                finally { request.end(); }
            } catch (Throwable problem) { ShellEntry.report(problem); }
        });
        group.addView(row);
        added=true;
    }

    private boolean eligible(Activity host,View icon,Object item) throws Exception {
        if ((!workspace.isInstance(item) && !app.isInstance(item)) || icon.getTag()!=item ||
                !icon.isAttachedToWindow() || !icon.isEnabled() || icon.getDisplay().getDisplayId()!=0 ||
                icon.getRootView()!=host.getWindow().getDecorView() || host.isFinishing() ||
                host.isDestroyed() || host.isInMultiWindowMode() ||
                !(boolean)callMethod(host,"hasBeenResumed") ||
                host.getSystemService(KeyguardManager.class).isDeviceLocked()) return false;
        if (!(callMethod(item,"getIntent") instanceof Intent intent) ||
                !(callMethod(item,"getTargetComponent") instanceof ComponentName target)) return false;
        if (!IconRequest.eligible(getIntField(item,"itemType"),
                Process.myUserHandle().equals(getObjectField(item,"user")),
                (boolean)callMethod(item,"isDisabled"),
                workspace.isInstance(item) && (boolean)callMethod(item,"hasPromiseIconUi"),
                Intent.ACTION_MAIN.equals(intent.getAction()),intent.hasCategory(Intent.CATEGORY_LAUNCHER),
                target.equals(intent.getComponent())) || intent.getSelector()!=null ||
                host.getPackageName().equals(target.getPackageName())) return false;
        Object db=callStaticMethod(trust,"getInstance",host);
        if ((boolean)callMethod(db,"isPackageProtected",target.getPackageName())) return false;
        try {
            ActivityInfo a=host.getPackageManager().getActivityInfo(target,PackageManager.ComponentInfoFlags.of(0));
            return a.enabled && a.exported && a.applicationInfo.enabled &&
                    (a.applicationInfo.flags&ApplicationInfo.FLAG_SUSPENDED)==0 &&
                    (boolean)callStaticMethod(ActivityInfo.class,"isResizeableMode",getIntField(a,"resizeMode"));
        } catch (PackageManager.NameNotFoundException gone) { return false; }
    }
}
