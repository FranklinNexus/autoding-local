package android.app;
import android.os.Bundle;
import android.content.Intent;
public class Activity {
    public Intent intent;
    public boolean closed, showWhenLocked, turnScreenOn;
    protected void onCreate(Bundle state) {}
    protected void onPostResume() {}
    protected void onDestroy() {}
    public Intent getIntent() { return intent; }
    public void finishAndRemoveTask() { closed = true; }
    public void setShowWhenLocked(boolean on) { showWhenLocked = on; }
    public void setTurnScreenOn(boolean on) { turnScreenOn = on; }
    public void setContentView(Object view) {}
}
