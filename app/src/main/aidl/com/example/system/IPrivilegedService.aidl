// IPrivilegedService.aidl
package com.example.system;

interface IPrivilegedService {
    int getUid();
    String executeCommand(String command);
    String readFileLine(String path);
    void destroy();
}
