// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

final class Engine {
    static { System.loadLibrary("flow"); }
    static native int plan(int connections, long length, int flags);
    static native int delay(int code, int attempt);
    static native boolean open(String roots, boolean peer, String userAgent);
    static native long[] add(String url, String directory, int split, String proxy, String ifRange, String pin, int mode, boolean ranges);
    static native boolean tick();
    static native long[] read(long gid);
    static native void halt(long gid);
    static native void close();
}
