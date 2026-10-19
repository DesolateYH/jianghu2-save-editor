package com.desolate.jianghueditor;

interface ISaveService {
    String listSaves() = 0;
    String readSave(String filename) = 1;
    String writeSave(String filename, String expectedHash, String changes) = 2;
    String listBackups(String filename) = 3;
    String restoreBackup(String filename, String expectedHash, String backup) = 4;
    void destroy() = 16777114;
}
