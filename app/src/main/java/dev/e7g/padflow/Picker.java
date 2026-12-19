package dev.e7g.padflow;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Locale;

/** No exported command channel: a launch is always an explicit user selection. */
public final class Picker extends Activity {
    private record Entry(String name, String key, ComponentName component) {}
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean launchPending;
    private int dp(int units) { return Math.round(getResources().getDisplayMetrics().density*units); }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setFocusableInTouchMode(true);
        page.requestFocus();
        LinearLayout heading=new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(this);
        title.setText(R.string.title);
        title.setTextSize(22);
        title.setSingleLine();
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        page.addView(heading);
        boolean supported=android.os.Build.VERSION.SDK_INT==37;
        TextView intro=new TextView(this);
        intro.setText(supported ? R.string.intro : R.string.unsupported);
        intro.setTextSize(15);
        intro.setPadding(0,dp(8),0,dp(10));
        page.addView(intro);
        if (supported) {
            Button help=new Button(this);
            help.setText(R.string.help);
            help.setContentDescription(getString(R.string.show_guide));
            help.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.title).setMessage(R.string.guide)
                    .setPositiveButton(android.R.string.ok,null).show());
            heading.addView(help);
        }
        SearchView search=new SearchView(this);
        search.setId(R.id.app_search);
        search.setIconifiedByDefault(false);
        search.setQueryHint(getString(R.string.search_apps));
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI |
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        search.setSaveEnabled(false);
        page.addView(search,new LinearLayout.LayoutParams(-1,dp(52)));
        ListView list=new ListView(this);
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView empty=new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setText(R.string.no_results);
        empty.setVisibility(View.GONE);
        page.addView(empty,new LinearLayout.LayoutParams(-1,0,1));
        list.setEmptyView(empty);
        page.setOnApplyWindowInsetsListener((v,i)->{
            Insets p=i.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int ime=i.getInsets(WindowInsets.Type.ime()).bottom;
            boolean tight=ime>0 || getResources().getConfiguration().screenHeightDp<400;
            intro.setVisibility(tight ? View.GONE : View.VISIBLE);
            heading.setVisibility(ime>0 ? View.GONE : View.VISIBLE);
            v.setPadding(p.left+dp(16),p.top+dp(12),p.right+dp(16),
                    Math.max(p.bottom,ime)+(ime>0 && isInMultiWindowMode() ? dp(36) : 0));
            return i;
        });
        setContentView(page);
        new Thread(()->{
            PackageManager pm=getPackageManager();
            ArrayList<Entry> apps=new ArrayList<>();
            Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for (var r:pm.queryIntentActivities(query,0)) {
                var a=r.activityInfo;
                if (a.exported && !getPackageName().equals(a.packageName)) {
                    String label=r.loadLabel(pm).toString();
                    apps.add(new Entry(label,label.toLowerCase(Locale.ROOT),new ComponentName(a.packageName,a.name)));
                }
            }
            Collator collator=Collator.getInstance();
            apps.sort((a,b)->collator.compare(a.name,b.name));
            runOnUiThread(()->{
                if (isFinishing() || isDestroyed()) return;
                ArrayList<Entry> visible=new ArrayList<>();
                BaseAdapter adapter=new BaseAdapter(){
                    public int getCount(){ return visible.size(); }
                    public Entry getItem(int i){ return visible.get(i); }
                    public long getItemId(int i){ return i; }
                    public View getView(int i,View old,ViewGroup parent) {
                        TextView row=old==null ? new TextView(Picker.this) : (TextView)old;
                        row.setText(getItem(i).name);
                        row.setTextSize(18);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setMinHeight(dp(58));
                        row.setPadding(dp(8),0,0,0);
                        return row;
                    }
                };
                list.setAdapter(adapter);
                SearchView.OnQueryTextListener filter=new SearchView.OnQueryTextListener(){
                    public boolean onQueryTextSubmit(String value) {
                        search.clearFocus();
                        return true;
                    }
                    public boolean onQueryTextChange(String value) {
                        String key=value.trim().toLowerCase(Locale.ROOT);
                        visible.clear();
                        for (Entry app:apps) if (app.key.contains(key)) visible.add(app);
                        adapter.notifyDataSetChanged();
                        list.setSelection(0);
                        return true;
                    }
                };
                search.setOnQueryTextListener(filter);
                filter.onQueryTextChange(search.getQuery().toString());
                list.setOnItemClickListener((l,v,i,id)->{
                    if (i>=0 && i<visible.size()) launch(visible.get(i).component);
                });
            });
        },"PadFlow-picker").start();
    }

    private void launch(ComponentName app) {
        if (launchPending) return;
        Rect area=new Rect(getWindowManager().getMaximumWindowMetrics().getBounds());
        int w=Math.min(dp(410), Math.round(area.width()*.72f));
        int h=Math.min(dp(590), Math.round(area.height()*.74f));
        int x=area.centerX()-w/2, y=area.centerY()-h/2;
        Bundle options=ActivityOptions.makeBasic().setLaunchBounds(new Rect(x,y,x+w,y+h)).toBundle();
        // The system remains the authority: non-resizable apps may open fullscreen.
        options.putInt("android.activity.windowingMode",5);
        try {
            launchPending = true;
            startActivity(Intent.makeMainActivity(app),options);
            /*
             * Picker is a launcher task, so leaving it alive after the target
             * starts keeps a fullscreen opaque window above the new freeform
             * task on some MIUI/HyperOS builds. Give ActivityTaskManager a
             * short handoff window, then remove only Picker's own task.
             */
            mainHandler.postDelayed(() -> {
                if (!isFinishing() && !isDestroyed()) finishAndRemoveTask();
            }, 450L);
        }
        catch (RuntimeException denied) {
            launchPending = false;
            Toast.makeText(this,"系统未允许该应用以小窗启动，请尝试系统最近任务菜单。",Toast.LENGTH_LONG).show();
        }
    }
}
