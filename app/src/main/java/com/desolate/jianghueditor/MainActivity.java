package com.desolate.jianghueditor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.os.IBinder;
import android.text.InputType;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int FG = Color.rgb(228,234,244), MUTED = Color.rgb(158,171,193);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<String, EditText> inputs = new LinkedHashMap<>();
    private LinearLayout body, fields, saveList;
    private TextView status, detail, notice;
    private Spinner category;
    private Button connect, refresh, apply, restore;
    private CheckBox stopped;
    private ISaveService service;
    private JSONObject current;
    private boolean busy, binding, rendering;
    private final Shizuku.UserServiceArgs args = new Shizuku.UserServiceArgs(
        new ComponentName("com.desolate.jianghueditor", SaveService.class.getName()))
        .daemon(false).processNameSuffix("save").debuggable(false).version(1);
    private final Shizuku.OnBinderReceivedListener received = () -> runOnUiThread(this::updateStatus);
    private final Shizuku.OnBinderDeadListener dead = () -> runOnUiThread(() -> {
        service = null; binding = false; updateStatus(); message("Shizuku 已断开，请重新连接");
    });
    private final Shizuku.OnRequestPermissionResultListener permission = (code, result) ->
        runOnUiThread(() -> { if (result == PackageManager.PERMISSION_GRANTED) bind(); else message("未获得 Shizuku 授权"); });
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            runOnUiThread(() -> {
                service = ISaveService.Stub.asInterface(binder);
                binding = false; updateStatus(); loadList();
            });
        }
        public void onServiceDisconnected(ComponentName name) {
            runOnUiThread(() -> { service = null; binding = false; updateStatus(); });
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(15,20,30));
        getWindow().setNavigationBarColor(Color.rgb(15,20,30));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = column();
        body.setPadding(dp(18), dp(18), dp(18), dp(28));
        body.setBackgroundColor(Color.rgb(15,20,30));
        scroll.addView(body); setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v,insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                scroll.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            } else {
                scroll.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        body.addView(text("江湖Ⅱ · 存档编辑", 25, FG));
        body.addView(text("Shizuku 直读直写 / 离线处理", 13, MUTED));
        status = text("", 14, MUTED); body.addView(status);
        connect = button("授权并连接 Shizuku", v -> authorize()); body.addView(connect);
        refresh = button("刷新存档列表", v -> loadList()); body.addView(refresh);
        body.addView(text("存档目录：Android/data/com.YiMoXuan.XYZJF/files", 12, MUTED));
        saveList = column(); body.addView(saveList);
        detail = text("连接后选择一个存档。", 16, FG); body.addView(detail);
        body.addView(text("下面是存档基础值，不是面板最终值。缺失字段不补写；等级字段锁定。输入暂存在界面，点击保存才写入。", 13, MUTED));
        category = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item,
            new String[]{"全部属性","基础属性","战斗与五行","人物与资源","武学与生活"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(adapter); body.addView(category);
        category.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> p, View v, int position, long id) {
                if (!rendering) filter();
            }
            public void onNothingSelected(android.widget.AdapterView<?> p) {}
        });
        fields = column(); body.addView(fields);
        stopped = new CheckBox(this);
        stopped.setText("我已退出并强行停止游戏，确认修改此存档");
        stopped.setTextColor(FG); body.addView(stopped);
        apply = button("备份并保存修改", v -> saveChanges()); body.addView(apply);
        restore = button("查看备份 / 恢复", v -> backups()); body.addView(restore);
        notice = text("", 13, MUTED); body.addView(notice);
        body.addView(text("备份保存在游戏目录的 JianghuEditorBackups 文件夹。卸载游戏或清除游戏数据可能删除这些备份，请另行保留重要存档。", 12, MUTED));
        Shizuku.addBinderReceivedListenerSticky(received);
        Shizuku.addBinderDeadListener(dead);
        Shizuku.addRequestPermissionResultListener(permission);
        updateStatus();
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
    private TextView text(String content, int size, int color) {
        TextView t = new TextView(this); t.setText(content); t.setTextSize(size);
        t.setTextColor(color); t.setPadding(0,dp(8),0,dp(8)); return t;
    }
    private Button button(String label, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false);
        b.setOnClickListener(listener); return b;
    }
    private void message(String value) { notice.setText(value); }
    private void updateStatus() {
        boolean running = Shizuku.pingBinder();
        status.setText(service != null ? "Shizuku 已连接，可以读取存档" :
            binding ? "正在连接用户服务…" : running ? "Shizuku 已启动，请授权并连接" : "Shizuku 未启动，请先在 Shizuku 应用中启动");
        connect.setEnabled(!busy && !binding);
        refresh.setEnabled(!busy && service != null);
        apply.setEnabled(!busy && service != null && current != null);
        restore.setEnabled(!busy && service != null && current != null);
        category.setEnabled(!busy);
        stopped.setEnabled(!busy);
        for (Map.Entry<String,EditText> e : inputs.entrySet())
            e.getValue().setEnabled(!busy && !e.getKey().equals("72"));
        for (int i=0; i<saveList.getChildCount(); i++) saveList.getChildAt(i).setEnabled(!busy);
    }
    private void authorize() {
        try {
            if (!Shizuku.pingBinder()) { message("请先打开 Shizuku 并启动服务，再回到这里。"); return; }
            if (Shizuku.isPreV11()) { message("请更新 Shizuku 后重试"); return; }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) bind();
            else Shizuku.requestPermission(1);
        } catch (Exception e) { message("授权失败：" + e.getMessage()); }
    }
    private void bind() {
        try { binding = true; updateStatus(); Shizuku.bindUserService(args, connection); }
        catch (Exception e) { binding = false; updateStatus(); message("连接失败：" + e.getMessage()); }
    }
    interface Call { String run(ISaveService target) throws Exception; }
    interface Success { void accept(Object data) throws Exception; }
    private void task(Call call, Success success) {
        if (busy || service == null) return;
        ISaveService target = service;
        busy = true; updateStatus(); message("正在处理，请稍候…");
        worker.execute(() -> {
            try {
                JSONObject reply = new JSONObject(call.run(target));
                if (!reply.getBoolean("ok")) throw new IllegalStateException(reply.optString("error"));
                Object data = reply.get("data");
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false;
                    try { message(""); success.accept(data); }
                    catch (Exception e) { message("处理失败：" + e.getMessage()); }
                    updateStatus();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    busy = false; updateStatus(); message("操作失败：" + e.getMessage());
                });
            }
        });
    }
    private boolean dirty() {
        if (current == null) return false;
        JSONObject values = current.optJSONObject("attributes");
        for (Map.Entry<String,EditText> e : inputs.entrySet())
            if (!e.getValue().getText().toString().trim().equals(values.opt(e.getKey()).toString())) return true;
        return false;
    }
    private void discardThen(Runnable action) {
        if (!dirty()) { action.run(); return; }
        new AlertDialog.Builder(this).setTitle("有未保存的修改")
            .setMessage("继续会丢弃当前输入的修改。")
            .setNegativeButton("取消",null).setPositiveButton("丢弃并继续",(d,w)->action.run()).show();
    }
    private void loadList() {
        discardThen(() -> task(ISaveService::listSaves, data -> {
            JSONArray list = (JSONArray)data;
            saveList.removeAllViews();
            if (list.length() == 0) message("目录可读取，但没有 savefile*.json 存档");
            for(int i=0;i<list.length();i++) {
                JSONObject item = list.getJSONObject(i);
                String file = item.getString("filename");
                String time = new java.text.SimpleDateFormat("MM-dd HH:mm",java.util.Locale.CHINA)
                    .format(new java.util.Date(item.getLong("modified")));
                saveList.addView(button(file + "  ·  " + time + "  ·  " +
                    String.format(java.util.Locale.CHINA,"%.1f MB",item.getLong("size")/1048576.0),
                    v -> discardThen(() -> load(file))));
            }
            current = null; inputs.clear(); fields.removeAllViews(); detail.setText("请选择存档，列表按最近修改排序。");
        }));
    }
    private void load(String file) { task(s -> s.readSave(file), data -> display((JSONObject)data)); }
    private void display(JSONObject data) throws Exception {
        current = data; inputs.clear(); fields.removeAllViews(); stopped.setChecked(false);
        detail.setText(data.getString("name") + "\n" + data.getString("filename") + " · " + data.getString("saveTime"));
        JSONObject attrs = data.getJSONObject("attributes");
        for(int id=0;id<SaveCodec.NAMES.length;id++) {
            String key = Integer.toString(id);
            if (!attrs.has(key)) continue;
            LinearLayout row = new LinearLayout(this);
            row.setTag(id); row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView label = text(SaveCodec.NAMES[id] + " [" + id + "]",14,FG);
            row.addView(label,new LinearLayout.LayoutParams(0,dp(54),1));
            EditText input = new EditText(this);
            input.setTextColor(FG); input.setTextSize(16); input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
            input.setSelectAllOnFocus(true); input.setText(attrs.get(key).toString());
            input.setEnabled(id != 72); inputs.put(key,input);
            row.addView(input,new LinearLayout.LayoutParams(dp(126),dp(54)));
            fields.addView(row);
        }
        filter();
    }
    private void filter() {
        if (fields == null) return;
        int cat = category.getSelectedItemPosition();
        for(int i=0;i<fields.getChildCount();i++) {
            View row = fields.getChildAt(i); int id = (Integer)row.getTag();
            boolean basic = id<=11 || id==12 || id==73 || id==83 || id==84;
            boolean combat = (id>=20&&id<=33)||(id>=74&&id<=82)||(id>=85&&id<=93);
            boolean life = id>=34&&id<=65;
            boolean character = (id>=13&&id<=19)||(id>=66&&id<=72)||id==94;
            row.setVisibility(cat==0||(cat==1&&basic)||(cat==2&&combat)||(cat==3&&character)||(cat==4&&life) ? View.VISIBLE : View.GONE);
        }
    }
    private void saveChanges() {
        if(current==null)return;
        if(!stopped.isChecked()){message("请先退出并强行停止游戏，然后勾选确认。");return;}
        try {
            JSONObject changes = new JSONObject(), before = current.getJSONObject("attributes");
            for(Map.Entry<String,EditText> e:inputs.entrySet()) {
                if(e.getKey().equals("72"))continue;
                BigDecimal n = new BigDecimal(e.getValue().getText().toString().trim());
                if(n.signum()<0||n.compareTo(new BigDecimal("1000000000"))>0)
                    throw new IllegalArgumentException(SaveCodec.NAMES[Integer.parseInt(e.getKey())]+" 超出允许范围");
                if(n.compareTo(new BigDecimal(before.get(e.getKey()).toString()))!=0) {
                    Number value;
                    try { value=n.longValueExact(); } catch(ArithmeticException ignored){value=n.doubleValue();}
                    changes.put(e.getKey(),value);
                }
            }
            if(changes.length()==0){message("没有需要保存的修改");return;}
            String file=current.getString("filename"), hash=current.getString("hash");
            task(s->s.writeSave(file,hash,changes.toString()), data->{
                JSONObject result=(JSONObject)data; display(result);
                message("保存成功，已回读校验。\n备份："+result.getString("backup"));
            });
        }catch(Exception e){message("输入无效："+e.getMessage());}
    }
    private void backups() {
        if(current==null)return;
        discardThen(()->{
            String file=current.optString("filename"), hash=current.optString("hash");
            task(s->s.listBackups(file),data->{
                JSONArray list=(JSONArray)data;
                if(list.length()==0){message("此存档尚无编辑器备份");return;}
                String[] names=new String[list.length()];
                for(int i=0;i<list.length();i++)names[i]=list.getString(i);
                new AlertDialog.Builder(this).setTitle("选择要恢复的备份")
                    .setItems(names,(d,index)->{
                        if(!stopped.isChecked()){message("恢复前也需要退出游戏并勾选确认");return;}
                        new AlertDialog.Builder(this).setTitle("确认恢复")
                            .setMessage("用此备份替换 "+file+"。恢复前会再次备份当前存档。")
                            .setNegativeButton("取消",null).setPositiveButton("恢复",(dialog,which)->
                                task(s->s.restoreBackup(file,hash,names[index]),result->{
                                    display((JSONObject)result); message("恢复成功，已备份恢复前的存档并回读校验");
                                })).show();
                    }).setNegativeButton("取消",null).show();
            });
        });
    }
    @Override protected void onDestroy() {
        Shizuku.removeBinderReceivedListener(received);
        Shizuku.removeBinderDeadListener(dead);
        Shizuku.removeRequestPermissionResultListener(permission);
        try { Shizuku.unbindUserService(args,connection,false); } catch(Exception ignored){}
        worker.shutdown();
        super.onDestroy();
    }
}
