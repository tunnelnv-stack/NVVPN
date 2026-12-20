package org.amnezia.awg;

/** JNI ABI of the official AmneziaWG Android library. Keep package and method names. */
public final class GoBackend {
    private GoBackend() {}
    static { System.loadLibrary("wg-go"); }
    public static native String awgGetConfig(int handle);
    public static native int awgGetSocketV4(int handle);
    public static native int awgGetSocketV6(int handle);
    public static native void awgTurnOff(int handle);
    public static native int awgTurnOn(String ifName, int tunFd, String settings);
    public static native String awgVersion();
}
