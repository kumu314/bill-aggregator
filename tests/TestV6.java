import com.kumu.billagg.StatusLogic;

/**
 * v6 tests: parsing Settings.Secure "enabled_notification_listeners"
 * (colon-separated flattened component names) for the status card.
 */
public class TestV6 {
    static int pass = 0, fail = 0;

    static void check(String name, boolean cond) {
        if (cond) { pass++; System.out.println("PASS " + name); }
        else { fail++; System.out.println("FAIL " + name); }
    }

    static final String PKG = "com.kumu.billagg";
    static final String OURS = "com.kumu.billagg/com.kumu.billagg.PayNotificationListener";

    public static void main(String[] args) {
        // present: sole entry, full class name
        check("present: sole full component",
                StatusLogic.isListenerEnabled(OURS, PKG));
        // present: short class form pkg/.Class
        check("present: short class form",
                StatusLogic.isListenerEnabled("com.kumu.billagg/.PayNotificationListener", PKG));
        // present: among others, first / middle / last
        check("present: first of several",
                StatusLogic.isListenerEnabled(OURS + ":com.tencent.mm/.push.X:com.eg.android.AlipayGphone/.Y", PKG));
        check("present: middle of several",
                StatusLogic.isListenerEnabled("com.tencent.mm/.push.X:" + OURS + ":com.icbc/.Z", PKG));
        check("present: last of several",
                StatusLogic.isListenerEnabled("com.tencent.mm/.push.X:" + OURS, PKG));
        // present: bare package entry (no slash)
        check("present: bare package entry",
                StatusLogic.isListenerEnabled("com.tencent.mm/.X:com.kumu.billagg", PKG));
        // present: whitespace around entries
        check("present: whitespace tolerated",
                StatusLogic.isListenerEnabled(" com.tencent.mm/.X : " + OURS + " ", PKG));

        // absent: other apps only
        check("absent: others only",
                !StatusLogic.isListenerEnabled("com.tencent.mm/.push.X:com.icbc/.Z", PKG));
        // absent: empty / null / separators only
        check("absent: empty string", !StatusLogic.isListenerEnabled("", PKG));
        check("absent: null", !StatusLogic.isListenerEnabled(null, PKG));
        check("absent: colons only", !StatusLogic.isListenerEnabled("::", PKG));
        check("absent: spaces only", !StatusLogic.isListenerEnabled("   ", PKG));
        // absent: null/empty package argument
        check("absent: null pkg", !StatusLogic.isListenerEnabled(OURS, null));
        check("absent: empty pkg", !StatusLogic.isListenerEnabled(OURS, ""));

        // similar-package prefix must NOT false-positive
        check("prefix: billagg2 is not billagg",
                !StatusLogic.isListenerEnabled("com.kumu.billagg2/com.kumu.billagg2.Listener", PKG));
        check("prefix: billagg.evil is not billagg",
                !StatusLogic.isListenerEnabled("com.kumu.billagg.evil/.Listener", PKG));
        check("prefix: bare billagg2",
                !StatusLogic.isListenerEnabled("com.kumu.billagg2", PKG));
        check("prefix: class name containing pkg does not count",
                !StatusLogic.isListenerEnabled("com.other.app/com.kumu.billagg.PayNotificationListener", PKG));
        // ...but a real entry alongside a lookalike still counts
        check("prefix: lookalike + real entry",
                StatusLogic.isListenerEnabled("com.kumu.billagg2/.L:" + OURS, PKG));

        System.out.println("TestV6: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
