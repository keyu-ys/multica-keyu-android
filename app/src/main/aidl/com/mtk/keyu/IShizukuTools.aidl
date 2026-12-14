package com.mtk.keyu;

import android.os.ParcelFileDescriptor;

interface IShizukuTools {
    void destroy() = 16777114;
    String installApkFromFd(in ParcelFileDescriptor pfd, long sizeBytes) = 1;
    String dumpCrashLogs(String targetPkg, int maxLines) = 2;
}
