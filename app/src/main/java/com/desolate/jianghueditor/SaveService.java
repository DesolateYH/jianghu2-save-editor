package com.desolate.jianghueditor;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

public class SaveService extends ISaveService.Stub {
    private static final File ROOT = new File(
        "/storage/emulated/0/Android/data/com.YiMoXuan.XYZJF/files");
    private static final File BACKUPS = new File(ROOT, "JianghuEditorBackups");
    private static final long MAX_BYTES = 128L * 1024 * 1024;

    public SaveService() {}
    interface Action { Object run() throws Exception; }
    private String reply(Action action) {
        JSONObject out = new JSONObject();
        try { out.put("ok", true); out.put("data", action.run()); }
        catch (Exception e) {
            try { out.put("ok", false); out.put("error",
                e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()); }
            catch (Exception ignored) {}
        }
        return out.toString();
    }
    private File save(String filename) throws Exception {
        if (filename == null || !filename.matches("savefile[0-9]+\\.json"))
            throw new IllegalArgumentException("非法存档文件名");
        File file = new File(ROOT, filename);
        if (!file.isFile()) throw new IllegalStateException("找不到存档：" + filename);
        return file;
    }
    private byte[] read(File file) throws Exception {
        if (file.length() > MAX_BYTES) throw new IllegalStateException("文件超过 128 MB，停止读取");
        return Files.readAllBytes(file.toPath());
    }
    private JSONObject snapshot(File file, byte[] bytes) throws Exception {
        String text = new String(bytes, StandardCharsets.UTF_8);
        return new JSONObject().put("filename", file.getName())
            .put("hash", SaveCodec.hash(bytes)).put("name", SaveCodec.meta(text, "playername"))
            .put("saveTime", SaveCodec.meta(text, "saveTime"))
            .put("attributes", SaveCodec.attributes(text));
    }
    @Override public synchronized String listSaves() {
        return reply(() -> {
            File[] files = ROOT.listFiles(f -> f.isFile() && f.getName().matches("savefile[0-9]+\\.json"));
            if (files == null) throw new IllegalStateException(
                "无法读取游戏目录，请检查 Shizuku 权限、系统限制或是否安装了游戏");
            Arrays.sort(files, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            JSONArray out = new JSONArray();
            for (File f : files) out.put(new JSONObject().put("filename", f.getName())
                .put("size", f.length()).put("modified", f.lastModified()));
            return out;
        });
    }
    @Override public synchronized String readSave(String filename) {
        return reply(() -> { File f = save(filename); return snapshot(f, read(f)); });
    }
    private void gameStopped() throws Exception {
        Process p = new ProcessBuilder("/system/bin/pidof", "com.YiMoXuan.XYZJF").start();
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[1024];
        int count;
        while ((count = p.getInputStream().read(chunk)) != -1) buffer.write(chunk, 0, count);
        String output = new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
        int result = p.waitFor();
        if (result == 0 && !output.isEmpty())
            throw new IllegalStateException("游戏仍在运行，请在系统设置中强行停止游戏后再保存");
        if (result != 0 && result != 1)
            throw new IllegalStateException("无法确认游戏已退出，停止写入");
    }
    private void durableWrite(File file, byte[] bytes) throws Exception {
        try (FileOutputStream stream = new FileOutputStream(file)) {
            stream.write(bytes);
            stream.getFD().sync();
        }
    }
    private File backup(File original, byte[] bytes) throws Exception {
        if (!BACKUPS.isDirectory() && !BACKUPS.mkdirs()) throw new IllegalStateException("无法创建备份目录");
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
        File folder = new File(BACKUPS, original.getName() + "." + stamp);
        if (!folder.mkdir()) throw new IllegalStateException("无法创建备份");
        File copy = new File(folder, original.getName());
        durableWrite(copy, bytes);
        if (!SaveCodec.hash(read(copy)).equals(SaveCodec.hash(bytes)))
            throw new IllegalStateException("备份校验失败");
        File meta = new File(ROOT, original.getName().replace(".json", ""));
        if (meta.isFile()) durableWrite(new File(folder, meta.getName()), read(meta));
        return folder;
    }
    private JSONObject commit(File file, String expectedHash, byte[] before, byte[] after) throws Exception {
        gameStopped();
        if (!SaveCodec.hash(before).equals(expectedHash))
            throw new IllegalStateException("存档已改变，请重新读取后再修改");
        File backup = backup(file, before);
        File temporary = File.createTempFile(".jianghu-editor-", ".tmp", ROOT);
        try {
            durableWrite(temporary, after);
            if (!SaveCodec.hash(read(temporary)).equals(SaveCodec.hash(after)))
                throw new IllegalStateException("临时文件校验失败");
            gameStopped();
            if (!SaveCodec.hash(read(file)).equals(expectedHash))
                throw new IllegalStateException("存档在保存期间发生变化，已取消写入");
            // Atomic rename prevents an interrupted write from leaving a truncated save.
            Files.move(temporary.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            byte[] verified = read(file);
            if (!SaveCodec.hash(verified).equals(SaveCodec.hash(after)))
                throw new IllegalStateException("写回校验失败，备份位于：" + backup);
            return snapshot(file, verified).put("backup", backup.getAbsolutePath());
        } finally { if (temporary.exists()) temporary.delete(); }
    }
    @Override public synchronized String writeSave(String filename, String expectedHash, String changes) {
        return reply(() -> {
            if (changes == null || changes.length() > 32768) throw new IllegalArgumentException("修改数据过大");
            File f = save(filename);
            byte[] before = read(f);
            String after = SaveCodec.patch(new String(before, StandardCharsets.UTF_8), new JSONObject(changes));
            return commit(f, expectedHash, before, after.getBytes(StandardCharsets.UTF_8));
        });
    }
    @Override public synchronized String listBackups(String filename) {
        return reply(() -> {
            save(filename);
            File[] folders = BACKUPS.listFiles(f -> f.isDirectory() &&
                f.getName().startsWith(filename + ".") && new File(f, filename).isFile());
            JSONArray out = new JSONArray();
            if (folders != null) {
                Arrays.sort(folders, (a,b) -> b.getName().compareTo(a.getName()));
                for (File f : folders) out.put(f.getName());
            }
            return out;
        });
    }
    @Override public synchronized String restoreBackup(String filename, String expectedHash, String name) {
        return reply(() -> {
            File f = save(filename);
            if (name == null || !name.matches(java.util.regex.Pattern.quote(filename) + "\\.[0-9-]+"))
                throw new IllegalArgumentException("非法备份文件名");
            byte[] after = read(new File(new File(BACKUPS, name), filename));
            SaveCodec.attributes(new String(after, StandardCharsets.UTF_8));
            return commit(f, expectedHash, read(f), after);
        });
    }
    @Override public void destroy() { System.exit(0); }
}
