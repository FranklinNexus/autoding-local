package org.autoding.research;
import android.graphics.Rect;
import android.os.Handler;
import android.view.accessibility.AccessibilityNodeInfo;
import java.lang.reflect.Method;
import java.lang.reflect.Field;
import java.util.function.Consumer;

public final class NativeUnlockHarness {
    static int checks, clicks;
    static String outcome;
    static boolean success;
    static int callbacks;
    static void check(boolean condition, String name) { if (!condition) throw new AssertionError(name); checks++; }
    static AccessibilityNodeInfo keypad() {
        AccessibilityNodeInfo root = new AccessibilityNodeInfo();
        AccessibilityNodeInfo entry = new AccessibilityNodeInfo();
        entry.id = root.pkg + ":id/fixedPinEntry"; entry.focused = true; entry.password = true;
        entry.bounds = new Rect(100, 500, 900, 600); root.children.add(entry);
        for (int n = 0; n < 10; n++) {
            AccessibilityNodeInfo key = new AccessibilityNodeInfo();
            key.id = root.pkg + ":id/key" + n; key.text = Integer.toString(n); key.clickable = true;
            key.bounds = new Rect(100 + n % 3 * 250, 900 + n / 3 * 200, 300 + n % 3 * 250, 1050 + n / 3 * 200);
            root.children.add(key);
        }
        return root;
    }
    static ProbeAccessibilityService reset() {
        NativeUnlock.cancel(); Handler.reset();
        ProbeAccessibilityService service = new ProbeAccessibilityService(); service.root = keypad(); ProbeAccessibilityService.active = service;
        PinStore.blocked = false; PinStore.saved = true; PinStore.begins = 0;
        PinStore.secret = new char[]{'1','2','3','4'}; PinStore.lastRead = null;
        clicks = 0; callbacks = 0; outcome = null; success = false;
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; service.root.children.get(0).text += "\u2022"; };
        return service;
    }
    static void start(ProbeAccessibilityService service) {
        NativeUnlock.start(service, (ok, code) -> { success = ok; outcome = code; callbacks++; });
    }
    static UnsecuredWakeActivity show(android.content.Intent intent) {
        UnsecuredWakeActivity window = new UnsecuredWakeActivity(); window.intent = intent;
        window.onCreate(null); if (!window.closed) window.onPostResume(); return window;
    }
    static ProbeAccessibilityService startPasswordFree() {
        ProbeAccessibilityService service = reset(); service.keyguard.secure = false;
        PinStore.saved = false; start(service); return service;
    }
    static void passwordFreeChecks() {
        ProbeAccessibilityService service = startPasswordFree();
        UnsecuredWakeActivity window = show(service.activityRequest);
        check(window.turnScreenOn && window.showWhenLocked, "visible system dismissal activity can wake device");
        Handler.step(); check(service.keyguard.dismissCount == 1, "asks Android for one non-secure dismissal");
        service.keyguard.dismissCallback.onDismissSucceeded(); Handler.step();
        check(callbacks == 0, "platform success without actual unlock is not enough");
        service.keyguard.locked = false; Handler.drain();
        check(success && "system-dismiss-verified".equals(outcome) && window.closed && callbacks == 1, "verified real unlock closes own window");
        check(PinStore.lastRead == null && clicks == 0 && service.swipeCount == 0, "non-secure dismissal never reads PIN or sends input");

        service = startPasswordFree(); window = show(service.activityRequest); Handler.step();
        service.keyguard.dismissCallback.onDismissError(); Handler.drain();
        check(!success && "system-dismiss-denied".equals(outcome) && callbacks == 1 && window.closed, "Android rejection ends request once");
        service = startPasswordFree(); window = show(service.activityRequest); Handler.step();
        service.keyguard.dismissCallback.onDismissCancelled(); Handler.drain();
        check(!success && "system-dismiss-cancelled".equals(outcome) && clicks == 0, "Android cancellation has no fallback gesture");
        service = startPasswordFree(); window = show(service.activityRequest); Handler.step();
        service.keyguard.secure = true; service.keyguard.locked = false;
        service.keyguard.dismissCallback.onDismissSucceeded(); Handler.drain();
        check(!success && "keyguard-state-changed".equals(outcome) && clicks == 0, "credential change wins over a late success");
        service = reset(); service.keyguard.secure = false; service.keyguard.simSecure = true; start(service);
        check(!success && service.activityRequest == null && "keyguard-state-changed".equals(outcome), "SIM PIN never prompts or sends input");
        service = startPasswordFree(); Handler.drain(); window = show(service.activityRequest);
        check(!success && "system-dismiss-timeout".equals(outcome) && callbacks == 1 && window.closed && !window.turnScreenOn, "late OEM activity after timeout cannot wake device");
        service = startPasswordFree(); window = show(service.activityRequest); Handler.step();
        NativeUnlock.cancel(); service.keyguard.dismissCallback.onDismissSucceeded(); Handler.drain();
        check(!success && callbacks == 1 && window.closed && "unlock-cancelled".equals(outcome), "stale platform success after cancellation ignored");
        service = startPasswordFree(); window = show(service.activityRequest); Handler.step();
        ProbeAccessibilityService.active = null; Handler.drain();
        check(!success && callbacks == 1 && window.closed && "service-disconnected".equals(outcome), "service loss ends non-secure attempt");
        service = reset(); service.keyguard.secure = false; service.keyguard.locked = false;
        service.power.interactive = false; start(service); window = show(service.activityRequest); Handler.step();
        check(callbacks == 0 && window.turnScreenOn, "screen-off without a keyguard still needs to wake");
        service.power.interactive = true; Handler.drain();
        check(success && service.keyguard.dismissCount == 0 && window.closed, "already-dismissed screen wakes without a dismissal or PIN");
    }
    static String inspect(AccessibilityNodeInfo root) throws Exception {
        ProbeAccessibilityService service = new ProbeAccessibilityService(); service.root = root;
        Method inspect = NativeUnlock.class.getDeclaredMethod("inspect", ProbeAccessibilityService.class, boolean.class);
        inspect.setAccessible(true); Object result = inspect.invoke(null, service, true);
        Field code = result.getClass().getDeclaredField("code"); code.setAccessible(true);
        String value = (String)code.get(result); ((AutoCloseable)result).close(); return value;
    }
    static void reject(String name, Consumer<AccessibilityNodeInfo> change, String expected) throws Exception {
        AccessibilityNodeInfo root = keypad(); change.accept(root); check(expected.equals(inspect(root)), name);
    }
    public static void main(String[] ignored) throws Exception {
        check("pin-ui-verified".equals(inspect(keypad())), "complete fresh keypad accepted");
        reject("other package", r -> r.pkg = "example.fixture", "pin-system-window-required");
        reject("large previous app is rejected before traversal", r -> {
            r.pkg = "example.fixture";
            for (int i = 0; i < 1030; i++) r.children.add(new AccessibilityNodeInfo());
        }, "pin-system-window-required");
        reject("redacted empty not established", r -> r.children.get(0).text = null, "pin-empty-unverified");
        reject("existing input", r -> r.children.get(0).text = "\u2022", "pin-empty-unverified");
        reject("unfocused input", r -> r.children.get(0).focused = false, "pin-entry-not-ready");
        reject("non-password input", r -> r.children.get(0).password = false, "pin-entry-not-ready");
        reject("missing digit", r -> r.children.remove(3), "pin-keypad-incomplete");
        reject("duplicate digit", r -> r.children.add(keypad().children.get(1)), "pin-keypad-ambiguous");
        reject("foreign digit", r -> r.children.get(1).pkg = "example.fixture", "pin-keypad-incomplete");
        reject("different window", r -> r.children.get(1).window++, "pin-keypad-incomplete");
        reject("not clickable", r -> r.children.get(1).clickable = false, "pin-keypad-ambiguous");
        reject("missing click action", r -> r.children.get(1).actions = 0, "pin-keypad-ambiguous");
        reject("conflicting label", r -> r.children.get(1).text = "8", "pin-key-label-mismatch");
        reject("overlapping keys", r -> r.children.get(1).bounds = r.children.get(2).bounds, "pin-keypad-geometry-invalid");
        reject("entry overlaps key", r -> r.children.get(0).bounds = r.children.get(1).bounds, "pin-keypad-geometry-invalid");
        reject("ambiguous entry", r -> r.children.add(keypad().children.get(0)), "pin-entry-ambiguous");
        reject("stale password node", r -> r.children.get(0).refreshResult = false, "pin-entry-stale");

        ProbeAccessibilityService service = reset();
        final ProbeAccessibilityService unlock = service;
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; unlock.root.children.get(0).text += "\u2022"; if (clicks == 4) unlock.keyguard.locked = false; };
        start(service); Handler.drain();
        check(success && "verified-unlocked".equals(outcome) && clicks == 4, "one complete verified attempt");
        check(!PinStore.blocked && PinStore.begins == 1 && callbacks == 1, "verified success clears exactly one guard");
        check(!service.power.lock.held, "wake released");
        check(java.util.Arrays.equals(PinStore.lastRead, new char[4]), "PIN char array wiped");

        service = reset(); start(service); Handler.drain();
        check(!success && "pin-not-verified".equals(outcome) && clicks == 4 && PinStore.blocked, "failed verification stops after one PIN");
        start(service); Handler.drain();
        check("pin-attempt-blocked".equals(outcome) && clicks == 4 && PinStore.begins == 1, "persistent guard prevents retry");

        service = reset(); PinStore.secret = new char[]{'1','2','3','4','5','6','7','8'};
        final ProbeAccessibilityService resetEntry = service;
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; resetEntry.root.children.get(0).text += "\u2022"; if (clicks == 6) resetEntry.root.children.get(0).text = ""; };
        start(service); Handler.drain();
        check(clicks == 6 && "pin-input-state-changed".equals(outcome) && PinStore.blocked, "automatic rejection reset never receives remaining digits");

        service = reset(); final ProbeAccessibilityService redact = service;
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; redact.root.children.get(0).text = null; };
        start(service); Handler.drain();
        check(clicks == 1 && "pin-input-state-changed".equals(outcome), "unknown post-key length stops continuation");

        service = reset(); start(service); Handler.step(); NativeUnlock.cancel(); Handler.drain();
        check(clicks == 0 && !PinStore.blocked && "unlock-cancelled".equals(outcome), "cancel before attempt causes zero keys");
        service = reset(); start(service); while (clicks == 0) Handler.step(); NativeUnlock.cancel(); Handler.drain();
        check(clicks == 1 && PinStore.blocked && "unlock-cancelled".equals(outcome), "cancel after first key stops all remaining keys and preserves guard");

        service = reset(); start(service); NativeUnlock.start(service, (ok, code) -> check("unlock-busy".equals(code), "concurrent request rejected"));
        NativeUnlock.cancel(); Handler.drain();
        service = reset(); service.root = null; service.loseGestureCallback = true; start(service); Handler.drain();
        check(clicks == 0 && "unlock-timeout".equals(outcome) && callbacks == 1, "missing gesture callback terminates at deadline");
        service = reset(); service.keyguard.locked = false; start(service); Handler.drain();
        check(success && "already-unlocked".equals(outcome) && clicks == 0 && PinStore.begins == 0, "unlocked phone does not consume attempt");
        service = reset(); start(service); ProbeAccessibilityService.active = null; Handler.drain();
        check(clicks == 0 && "service-disconnected".equals(outcome), "service loss stops before typing");

        service = reset(); final ProbeAccessibilityService cache = service;
        AccessibilityNodeInfo cachedEntry = cache.root.children.get(0);
        cachedEntry.refreshHandler = node -> node.text = "\u2022".repeat(clicks);
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; if (clicks == 4) cache.keyguard.locked = false; };
        start(service); Handler.drain();
        check(success && clicks == 4 && cachedEntry.refreshCount >= 4, "fresh password node defeats unchanged child cache");

        service = reset(); final ProbeAccessibilityService delayed = service;
        AccessibilityNodeInfo.clickHandler = node -> {
            clicks++; final int progress = clicks;
            new Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                delayed.root.children.get(0).text = "\u2022".repeat(progress);
                if (progress == 4) delayed.keyguard.locked = false;
            }, 650);
        };
        start(service); Handler.drain();
        check(success && clicks == 4 && PinStore.begins == 1, "delayed acknowledgements wait without repeating digits");

        service = reset(); AccessibilityNodeInfo.clickHandler = node -> clicks++;
        start(service); Handler.drain();
        check(clicks == 1 && "pin-progress-unconfirmed".equals(outcome) && PinStore.blocked, "missing acknowledgement times out without resending");

        service = reset(); final ProbeAccessibilityService resetAfterAck = service;
        AccessibilityNodeInfo.clickHandler = node -> {
            clicks++; resetAfterAck.root.children.get(0).text = "\u2022";
            new Handler(android.os.Looper.getMainLooper()).postDelayed(() -> resetAfterAck.root.children.get(0).text = "", 170);
        };
        start(service); Handler.drain();
        check(clicks == 1 && "pin-input-state-changed".equals(outcome), "reset after confirmed progress prevents next digit");

        service = reset(); final ProbeAccessibilityService jumped = service;
        AccessibilityNodeInfo.clickHandler = node -> { clicks++; jumped.root.children.get(0).text = "\u2022\u2022"; };
        start(service); Handler.drain();
        check(clicks == 1 && "pin-input-state-changed".equals(outcome), "unexpected extra progress stops immediately");

        service = reset(); AccessibilityNodeInfo.clickHandler = node -> clicks++;
        start(service); while (clicks == 0) Handler.step(); NativeUnlock.cancel(); Handler.drain();
        check(clicks == 1 && "unlock-cancelled".equals(outcome) && PinStore.blocked, "cancelling during acknowledgement wait preserves one-key limit");
        service=reset();final ProbeAccessibilityService slow=service;slow.root=new AccessibilityNodeInfo();slow.root.pkg="example.previous.app";
        new Handler(android.os.Looper.getMainLooper()).postDelayed(()->slow.root=keypad(),6900);
        AccessibilityNodeInfo.clickHandler=node->{clicks++;slow.root.children.get(0).text+="\u2022";if(clicks==4)slow.keyguard.locked=false;};
        start(slow);Handler.drain();
        check(success&&clicks==4&&PinStore.begins==1&&slow.swipeCount==1,"late arrival of the active system keypad needs no extra reveal or attempt");
        service=reset();service.root.pkg="example.unknown";start(service);Handler.drain();
        check(clicks==0&&PinStore.begins==0&&"pin-system-window-not-seen".equals(outcome),"persistent unknown window never receives PIN");
        check(service.swipeCount==1&&callbacks==1,"unknown window receives no second reveal");
        service=reset(); final ProbeAccessibilityService lost=service; lost.root=new AccessibilityNodeInfo();
        new Handler(android.os.Looper.getMainLooper()).postDelayed(()->lost.root.pkg="example.other",1200);
        start(lost); Handler.drain();
        check(clicks==0&&PinStore.begins==0&&"pin-system-window-lost".equals(outcome),"system lock screen disappearing is distinct from never seeing it");
        service=reset(); final ProbeAccessibilityService waking=service; waking.power.interactive=false;
        new Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
            check(waking.homeCount==0&&waking.swipeCount==0&&PinStore.begins==0,"no actions before the display wakes");
            waking.power.interactive=true;
        },2000);
        AccessibilityNodeInfo.clickHandler=node->{clicks++;waking.root.children.get(0).text+="\u2022";if(clicks==4)waking.keyguard.locked=false;};
        start(waking); Handler.drain();
        check(success&&clicks==4&&PinStore.begins==1,"late display wake verifies one attempt");
        service=reset(); service.power.interactive=false; start(service); Handler.drain();
        check("pin-screen-not-interactive".equals(outcome)&&service.homeCount==0&&service.swipeCount==0&&clicks==0&&callbacks==1,
            "screen that never wakes finishes without actions");
        service=reset();final ProbeAccessibilityService twice=service;twice.root=new AccessibilityNodeInfo();
        new Handler(android.os.Looper.getMainLooper()).postDelayed(()->twice.revealed=keypad(),4500);
        AccessibilityNodeInfo.clickHandler=node->{clicks++;twice.root.children.get(0).text+="\u2022";if(clicks==4)twice.keyguard.locked=false;};
        start(twice);Handler.drain();
        check(success&&twice.swipeCount==2&&PinStore.begins==1,"second bounded reveal only on verified system window");
        service=reset();service.root=new AccessibilityNodeInfo();start(service);Handler.drain();
        check(service.swipeCount==2&&clicks==0&&callbacks==1,"unavailable keypad stops after two reveals without typing");
        passwordFreeChecks();
        System.out.println("Passed " + checks + " native unlock fixture checks; no device or real credential accessed.");
    }
}
