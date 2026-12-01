package android.content;
public class Intent {
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000, FLAG_ACTIVITY_MULTIPLE_TASK = 0x08000000;
    private String key, value;
    public Intent(Object context, Class<?> type) {}
    public Intent addFlags(int flags) { return this; }
    public Intent putExtra(String key, String value) { this.key = key; this.value = value; return this; }
    public String getStringExtra(String key) { return key.equals(this.key) ? value : null; }
}
