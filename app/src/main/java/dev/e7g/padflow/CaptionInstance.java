package dev.e7g.padflow;

import android.app.ActivityManager;
import android.app.ActivityManager.RunningTaskInfo;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Process;
import android.os.UserHandle;
import static de.robv.android.xposed.XposedHelpers.*;

/** Menu only. Ask Shell for multi-instance policy, then resolve a public
 * launcher entry in the active primary profile. Never replay task data. */
final class CaptionInstance {
    static InstanceTarget preview(Context ctx,Object decor,RunningTaskInfo info) {
        if (ShellEntry.phone()) return null;
        try {
            ComponentName base=info.baseActivity,top=info.topActivity;
            int user=getIntField(info,"userId");
            if (base==null || top==null || user!=0 || !base.getPackageName().equals(top.getPackageName())
                    || !getBooleanField(info,"supportsMultiWindow") || !getBooleanField(info,"isResizeable")
                    || (boolean)callMethod(info,"hasParentTask")) return null;
            Object helper=getObjectField(decor,"mMultiInstanceHelper");
            boolean multi=(boolean)callMethod(helper,"supportsMultiInstanceSplit",user,base);
            if (!multi) return null;
            int ctxUser=(int)callMethod(ctx,"getUserId");
            int current=(int)callStaticMethod(ActivityManager.class,"getCurrentUser");
            if (ctxUser!=user || current!=user) return null;
            PackageManager pm=ctx.getPackageManager();
            Intent entry=pm.getLaunchIntentForPackage(base.getPackageName());
            if (entry==null || !Intent.ACTION_MAIN.equals(entry.getAction()) ||
                    !entry.hasCategory(Intent.CATEGORY_LAUNCHER) || !base.equals(entry.getComponent())) return null;
            ActivityInfo a=pm.getActivityInfo(base,PackageManager.ComponentInfoFlags.of(0));
            ApplicationInfo app=a.applicationInfo;
            if (app==null || !base.getClassName().equals(a.name) ||
                    !Process.myUserHandle().equals(UserHandle.getUserHandleForUid(app.uid))) return null;
            boolean restricted=a.permission!=null || !a.enabled || !app.enabled ||
                    (app.flags&ApplicationInfo.FLAG_SUSPENDED)!=0;
            return InstanceTarget.select(info.taskId,app.uid,user,ctxUser,current,base.getPackageName(),
                    top.getPackageName(),a.packageName,a.name,multi,a.exported,
                    a.launchMode==ActivityInfo.LAUNCH_MULTIPLE || a.launchMode==ActivityInfo.LAUNCH_SINGLE_TOP,
                    restricted);
        } catch (PackageManager.NameNotFoundException unavailable) {
            return null;
        } catch (Throwable unavailable) { ShellEntry.report(unavailable); return null; }
    }

    static void launch(Context ctx,Object decor,RunningTaskInfo live,InstanceTarget shown,Motion m) {
        if (shown==null || !shown.equals(preview(ctx,decor,live))) return;
        InstanceTarget.Bounds p=InstanceTarget.beside(m);
        if (p==null) return;
        ActivityOptions options=ActivityOptions.makeBasic();
        options.setLaunchDisplayId(0);
        options.setLaunchBounds(new Rect(p.x(),p.y(),p.x()+p.width(),p.y()+p.height()));
        callMethod(options,"setLaunchWindowingMode",5);
        Intent start=Intent.makeMainActivity(new ComponentName(shown.pkg(),shown.activity()))
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        ctx.startActivity(start,options.toBundle());
    }
}
