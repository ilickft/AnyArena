// IPrivilegedService.aidl
package com.example.system;

interface IPrivilegedService {
    int getUid();
    String executeCommand(String command);
    String readFileLine(String path);
    boolean injectMotion(int displayId, int action, float x, float y, long downTime, long eventTime);
    String startShellRecording(String path, int scalePercent, int fps, int bitrateMbps, int audioMode);
    String stopShellRecording();
    boolean isShellRecording();
    void destroy();
}
