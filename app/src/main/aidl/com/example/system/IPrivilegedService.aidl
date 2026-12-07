// IPrivilegedService.aidl
package com.example.system;

interface IPrivilegedService {
    int getUid();
    String executeCommand(String command);
    String readFileLine(String path);
    boolean injectMotion(int displayId, int action, float x, float y, long downTime, long eventTime);
    void destroy();
}
