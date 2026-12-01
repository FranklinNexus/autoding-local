package android.app;
public final class KeyguardManager {
    public boolean locked = true, secure = true;
    public boolean isKeyguardLocked() { return locked; }
    public boolean isDeviceSecure() { return secure; }
    public boolean simSecure;
    public int dismissCount;
    public KeyguardDismissCallback dismissCallback;
    public boolean isKeyguardSecure() { return secure || simSecure; }
    public void requestDismissKeyguard(Activity window, KeyguardDismissCallback callback) {
        dismissCount++; dismissCallback = callback;
    }
    public abstract static class KeyguardDismissCallback {
        public void onDismissSucceeded() {}
        public void onDismissCancelled() {}
        public void onDismissError() {}
    }
}
