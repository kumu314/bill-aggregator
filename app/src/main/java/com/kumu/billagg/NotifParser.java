package com.kumu.billagg;

import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
* Pure-Java (no Android deps) parsing of payment notifications.
*
* Expense side calibrated on real samples from the user's phone (v3):
* 1) WeChat: title="微信支付" text="[5条]微信支付: 已支付¥9.90"
* -> 支出 9.90, no payee, title 微信支付（待填收款方）
* 2) Alipay: title="交易提醒" text="你有一笔6.81元的支出，点击领6元话费券。"
* -> 支出 6.81 (the 6元话费券 is a coupon trap), title 支付宝支出（待填收款方）
* 3) Bank app: title="动账通知"
* text="尾号XXXX卡12月11日10:28支出(消费支付宝-上海拉扎斯信息科技有限公司)6.81元"
* -> 支出 6.81, source 支付宝, title 上海拉扎斯信息科技有限公司 (merged with #2)
*
* Income side (v7, user asked: "如果我是收款方呢？别人转账/收红包记得到吗"):
* WeChat/Alipay arrival notifications （收款到账 / 已存入零钱 / 转账到账 /
* 红包已存入零钱 / 退款到账 / 一笔X元的收入 / 余额到账…) record as 收入，
* extracting the payer when named （来自X的转账、X向你转账、收到X的红包…),
* otherwise a 待填付款方 placeholder that bank 动账 / bill-file import can
* backfill exactly like expense placeholders.
*
* Anti-false-record guards (v7): an unclaimed chat red packet
* ("[微信红包]恭喜发财"), a pending transfer ("[转账]请你收款"), and
* marketing ("点击领取红包，最高可得88元", 话费券/优惠券 lures) carry no
* actual-arrival semantics and are NOT recorded. A wallet notification
* needs a strong transaction signal （已支付/支付成功/一笔支出… for expense,
* 到账/已存入/收款成功/一笔收入… for income); plain chat mentioning money
* is ignored (it still lands in the notification log for calibration).
* Income formats are not yet calibrated on real samples — the log is the
* calibration source.
*/
public class NotifParser {

public static final String SRC_WECHAT = "微信";
public static final String SRC_ALIPAY = "支付宝";
public static final String SRC_BANK = "银行卡";
public static final String DIR_OUT = "支出";
public static final String DIR_IN = "收入";

// Bank app confirmed by the user (v4): 中国工商银行 (ICBC).
public static final String PKG_ICBC = "com.icbc";
public static final String PKG_WECHAT = "com.tencent.mm";
public static final String PKG_ALIPAY = "com.eg.android.AlipayGphone";

public static boolean isIcbcPackage(String pkg) {
return PKG_ICBC.equals(pkg);
}

/** Short human label for a notification's originating app, or "" if unknown. */
public static String packageLabel(String pkg) {
if (PKG_ICBC.equals(pkg)) return "工行";
if (PKG_WECHAT.equals(pkg)) return "微信";
if (PKG_ALIPAY.equals(pkg)) return "支付宝";
return "";
}

/**
* For ICBC notifications: process/log only ones matching 动账/支出/收入
* patterns (not ICBC ads or unrelated pushes).
*/
public static boolean isIcbcBankCandidate(String title, String text) {
String t = (title == null? "": title) + " " + stripGroupPrefix(text == null? "": text);
if (isBankNotice(title, text)) return true;
if (t.contains("动账")) return true;
return (t.contains("支出") || t.contains("收入")) && amountCents(t)!= null;
}

/** One parsed notification transaction. */
public static class Parsed {
public String source; // 微信 / 支付宝 / 银行卡
public long amountCents;
public String direction; // 支出 / 收入
public String title; // merchant/payer, or …（待填收款方/待填付款方）
public long ts; // epoch millis (bank text time, else post time)
public String category;
public String note; // contains raw notification text
public boolean bankNotice; // true if from a bank 动账通知
public boolean payeeMissing; // title is a 待填 placeholder (either direction)

public MergeLogic.Entry toEntry() {
MergeLogic.Entry e = new MergeLogic.Entry();
e.source = source;
e.amountCents = amountCents;
e.direction = direction;
e.title = title;
e.ts = ts;
e.category = category;
e.note = note;
return e;
}
}

// ---------------- text cleanup ----------------

private static final Pattern GROUP_PREFIX = Pattern.compile("^\\s*[\\[\u3010]\\s*\\d+\\s*\u6761\\s*[\\]\u3011]\\s*");

/** Strip a leading "[5条]" / "" group-summary prefix (may repeat). */
public static String stripGroupPrefix(String s) {
if (s == null) return "";
String out = s.trim();
Matcher m = GROUP_PREFIX.matcher(out);
while (m.find()) {
out = out.substring(m.end()).trim();
m = GROUP_PREFIX.matcher(out);
}
return out;
}

// ---------------- amount selection (coupon-trap safe) ----------------

// "一笔6.81元的支出" / "一笔¥6.81的收入"
private static final Pattern AMT_YIBI =
Pattern.compile("一笔\\s*[¥￥]?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元?\\s*的\\s*(支出|收入)");
// amount adjacent to a direction/payment keyword: 已支付¥9.90, 支出6.81元, 到账100.00元
private static final Pattern AMT_NEAR_KW = Pattern.compile(
"(?:已支付|支付成功|付款成功|已付款|成功付款|成功支付|支出|收入|消费|扣款|收款|到账|存入|退款|转账|付款|支付)"
+ "[^0-9¥￥]{0,6}[¥￥]?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元?");
private static final Pattern AMT_ANY =
Pattern.compile("(?:[¥￥]\\s*(\\d+(?:\\.\\d{1,2})?)|(\\d+(?:\\.\\d{1,2})?)\\s*元)");

private static final String[] COUPON_WORDS = {"话费券", "优惠券", "红包", "立减", "返现", "抵扣券", "代金券", "满减"};

/** True if the amount at [start,end) sits in a coupon context like 领6元话费券. */
private static boolean isCouponAmount(String text, int start, int end) {
int from = Math.max(0, start - 4);
int to = Math.min(text.length(), end + 6);
String around = text.substring(from, to);
// v7: a red packet that actually arrived ("红包¥5.00已存入零钱") is real
// money, not a coupon lure — arrival words nearby cancel the trap.
String wider = text.substring(Math.max(0, start - 8), Math.min(text.length(), end + 10));
if (wider.contains("已存入") || wider.contains("存入零钱") || wider.contains("到账")
|| wider.contains("收款成功") || wider.contains("已领取") || wider.contains("领取成功")) {
// still a trap if it is explicitly a voucher amount
if (around.contains("话费券") || around.contains("优惠券") || around.contains("抵扣券")
|| around.contains("代金券")) return true;
return false;
}
for (String w: COUPON_WORDS) if (around.contains(w)) return true;
// "领6元…" / "送6元…" directly before the amount
String before = text.substring(from, start);
if (before.endsWith("领") || before.endsWith("送") || before.endsWith("得")) {
String after = text.substring(end, to);
if (after.contains("券") || after.contains("红包")) return true;
}
return false;
}

private static Long toCents(String g) {
try {
double d = Double.parseDouble(g);
if (d > 0) return Math.round(d * 100);
} catch (Exception ignored) {}
return null;
}

/**
* Pick the transaction amount, avoiding coupon traps.
* Priority: 一笔X元的支出/收入 > amount next to payment keyword > first ¥/元 amount
* that is not in a coupon context.
*/
public static Long amountCents(String text) {
if (text == null) return null;
String t = stripGroupPrefix(text);
Matcher m = AMT_YIBI.matcher(t);
if (m.find()) {
Long c = toCents(m.group(1));
if (c!= null) return c;
}
m = AMT_NEAR_KW.matcher(t);
while (m.find()) {
if (isCouponAmount(t, m.start(1), m.end(1))) continue;
Long c = toCents(m.group(1));
if (c!= null) return c;
}
m = AMT_ANY.matcher(t);
while (m.find()) {
int gs = m.group(1)!= null? m.start(1): m.start(2);
int ge = m.group(1)!= null? m.end(1): m.end(2);
if (isCouponAmount(t, gs, ge)) continue;
Long c = toCents(m.group(1)!= null? m.group(1): m.group(2));
if (c!= null) return c;
}
return null;
}

public static boolean isPayment(String all) {
if (all == null) return false;
return all.contains("付款") || all.contains("支付") || all.contains("消费")
|| all.contains("收款") || all.contains("扣款") || all.contains("到账")
|| all.contains("转账") || all.contains("支出") || all.contains("收入")
|| all.contains("红包") || all.contains("退款") || all.contains("存入");
}

public static boolean isIncome(String all) {
if (all == null) return false;
if (all.contains("已支付") || all.contains("支付成功") || all.contains("付款成功")
|| all.contains("已付款")) return false;
return all.contains("收款") || all.contains("到账") || all.contains("收入")
|| all.contains("已存入") || all.contains("存入零钱") || all.contains("退款");
}

// ---------------- v7: strong signals + anti-false-record ----------------

private static boolean hasAny(String t, String... needles) {
for (String n: needles) if (t.contains(n)) return true;
return false;
}

/** Money actually left the account. */
static boolean hasExpenseSignal(String all) {
return hasAny(all, "已支付", "支付成功", "付款成功", "已付款", "成功付款", "成功支付",
"扣款成功", "已扣款", "消费成功", "支出");
}

/** Money actually arrived (not merely offered / pending). */
static boolean hasIncomeSignal(String all) {
if (hasAny(all, "已存入", "存入零钱", "收款到账", "已到账", "到账", "收款成功",
"已收款", "退款成功", "已退款", "退款到账", "余额到账", "收入")) return true;
// "收到来自X的转账" / "收到X的转账" — received, not pending
if (all.contains("收到") && all.contains("转账")) return true;
// "X向你转账¥100" from the wallet service itself (pending ones say 请收款，
// which is rejected earlier); a bare chat mention has no amount pattern
// tied to it in practice and stays in the log for calibration.
if (all.contains("向你转账")) return true;
// red packet actually claimed
if (all.contains("红包") && hasAny(all, "已领取", "领取成功", "已拆")) return true;
return false;
}

/**
* True for notifications that must NOT be recorded: unclaimed chat red
* packets, pending transfers awaiting acceptance, and marketing lures
* with no actual-arrival semantics.
*/
static boolean isNonTransaction(String all) {
boolean arrived = hasAny(all, "已存入", "存入零钱", "到账", "收款成功", "已收款",
"退款成功", "已退款");
boolean paid = hasAny(all, "已支付", "支付成功", "付款成功", "已付款", "一笔");
// chat previews of unclaimed items: "[微信红包]…", "[转账]请你收款"
if (hasAny(all, "[微信红包]", "\u3010微信红包\u3011", "[红包]", "[转账]", "\u3010转账\u3011") &&!arrived) return true;
// pending transfer: money has not arrived until accepted
if (hasAny(all, "请收款", "请你收款", "待收款", "等待收款", "请确认收款") &&!arrived) return true;
// marketing lures without a real transaction signal
if (!arrived &&!paid && hasAny(all, "最高可得", "点击领取", "领红包", "红包雨",
"瓜分", "抽奖", "赢取", "领券", "话费券", "优惠券", "立减金", "免费领")) return true;
return false;
}

// ---------------- payee / payer extraction ----------------

private static final Pattern[] PAYEE_PATTERNS = {
Pattern.compile("收款方[:：]\\s*([^，,。；;\\n\\s：:]{1,30})"),
Pattern.compile("商户[:：]\\s*([^，,。；;\\n\\s：:]{1,30})"),
Pattern.compile("向\\s*([^，,。；;\\n]{1,30}?)\\s*(?:付款|支付|转账)"),
Pattern.compile("付款给\\s*([^，,。；;\\n]{1,30})"),
Pattern.compile("在\\s*([^，,。；;\\n]{1,30}?)\\s*(?:消费|付款|支付|扫码)"),
Pattern.compile("来自\\s*([^，,。；;\\n]{1,30}?)\\s*(?:的)?\\s*(?:转账|收款|付款)"),
Pattern.compile("([\\u4e00-\\u9fa5A-Za-z0-9·\\-]{2,30}?)\\s*收款"),
};

/** Extract payee/merchant name (expense side), or "" if none found. */
public static String payee(String all) {
if (all == null) return "";
String t = stripGroupPrefix(all);
for (Pattern p: PAYEE_PATTERNS) {
Matcher m = p.matcher(t);
if (m.find()) {
String g = clean(m.group(1));
if (isPlausibleName(g)) return g;
}
}
return "";
}

private static final Pattern[] PAYER_PATTERNS = {
Pattern.compile("付款方[:：]\\s*([^，,。；;\\n\\s：:]{1,30})"),
Pattern.compile("转账人[:：]\\s*([^，,。；;\\n\\s：:]{1,30})"),
Pattern.compile("来自\\s*([^，,。；;\\n]{1,30}?)\\s*的\\s*(?:转账|红包|付款|汇款)"),
Pattern.compile("收到\\s*([^，,。；;\\n]{1,30}?)\\s*的\\s*(?:转账|红包|付款|汇款)"),
Pattern.compile("([^，,。；;\\n\\s]{1,30}?)\\s*向你\\s*(?:转账|付款|发红包|发了一个红包)"),
Pattern.compile("领取了?\\s*([^，,。；;\\n]{1,30}?)\\s*的红包"),
Pattern.compile("([^，,。；;\\n\\s]{1,30}?)\\s*的红包\\s*(?:已|，|,|。|\\s)"),
Pattern.compile("对方[:：]\\s*([^，,。；;\\n\\s：:]{1,30})"),
};

/** Extract payer name (income side: who sent the money), or "" if none. */
public static String payer(String all) {
if (all == null) return "";
String t = stripGroupPrefix(all);
for (Pattern p: PAYER_PATTERNS) {
Matcher m = p.matcher(t);
if (m.find()) {
String g = clean(m.group(1));
// strip leading wallet-service words the lazy match may swallow
g = g.replaceFirst("^(微信支付|支付宝|微信|你已|你|已)", "").trim();
if (isPlausibleName(g)) return g;
}
}
return "";
}

private static boolean isPlausibleName(String g) {
return g.length() >= 1 &&!g.contains("成功") &&!g.contains("金额")
&&!g.contains("微信支付") &&!g.contains("支付宝")
&&!g.contains("到账") &&!g.contains("存入") &&!g.contains("零钱")
&&!g.equals("你") &&!g.equals("微信") &&!g.equals("红包")
&&!g.equals("转账") &&!g.equals("收款");
}

private static String clean(String s) {
if (s == null) return "";
s = s.trim();
s = s.replaceAll("[¥￥]\\s*\\d+(\\.\\d{1,2})?\\s*元?$", "").trim();
s = s.replaceAll("[，,。；;：:\\s]+$", "").trim();
if (s.length() > 30) s = s.substring(0, 30);
return s;
}

/** Guess a two-level category from payee/payer+text (see CategoryLogic). */
public static String guessCategory(String all, boolean income) {
return CategoryLogic.guess(all, income);
}

/** v14: canteen/restaurant merchants get a meal by payment time. */
public static String guessCategory(String all, boolean income, long ts) {
return CategoryLogic.guessAt(all, income, ts);
}

// ---------------- bank 动账通知 ----------------

// 尾号XXXX卡12月11日10:28支出(消费支付宝-上海拉扎斯信息科技有限公司)6.81元
private static final Pattern BANK_FULL = Pattern.compile(
"(?:尾号\\s*\\d+\\s*卡)?\\s*(\\d{1,2})月(\\d{1,2})日\\s*(\\d{1,2}):(\\d{2})\\s*"
+ "(支出|收入)\\s*[（(]([^）)]+)[）)]\\s*[¥￥]?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元");
// same without the date, or amount before the parenthesis
private static final Pattern BANK_NODATE = Pattern.compile(
"(支出|收入)\\s*[（(]([^）)]+)[）)]\\s*[¥￥]?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元");
private static final Pattern BANK_AMT_FIRST = Pattern.compile(
"(?:尾号\\s*\\d+\\s*卡)?\\s*(?:(\\d{1,2})月(\\d{1,2})日\\s*(\\d{1,2}):(\\d{2})\\s*)?"
+ "(支出|收入)\\s*[¥￥]?\\s*(\\d+(?:\\.\\d{1,2})?)\\s*元\\s*[（(]([^）)]+)[）)]");

/** Pattern-specific check: is this a bank 动账通知 we should process (any package)? */
public static boolean isBankNotice(String title, String text) {
String t = (title == null? "": title) + " " + stripGroupPrefix(text == null? "": text);
if (BANK_FULL.matcher(t).find() || BANK_AMT_FIRST.matcher(t).find()) return true;
return t.contains("动账通知") && BANK_NODATE.matcher(t).find();
}

/** Parse a bank 动账通知. Returns null if it doesn't match the pattern. */
public static Parsed parseBank(String title, String text, long postTs) {
String raw = ((title == null? "": title) + " " + stripGroupPrefix(text == null? "": text)).trim();
String direction = null, inside = null, amtStr = null;
int mon = -1, day = -1, hh = -1, mm = -1;
Matcher m = BANK_FULL.matcher(raw);
if (m.find()) {
mon = Integer.parseInt(m.group(1)); day = Integer.parseInt(m.group(2));
hh = Integer.parseInt(m.group(3)); mm = Integer.parseInt(m.group(4));
direction = m.group(5); inside = m.group(6); amtStr = m.group(7);
} else if ((m = BANK_AMT_FIRST.matcher(raw)).find()) {
if (m.group(1)!= null) {
mon = Integer.parseInt(m.group(1)); day = Integer.parseInt(m.group(2));
hh = Integer.parseInt(m.group(3)); mm = Integer.parseInt(m.group(4));
}
direction = m.group(5); amtStr = m.group(6); inside = m.group(7);
} else if (raw.contains("动账通知") && (m = BANK_NODATE.matcher(raw)).find()) {
direction = m.group(1); inside = m.group(2); amtStr = m.group(3);
} else {
return null;
}
Long cents = toCents(amtStr);
if (cents == null) return null;

// inside: "消费支付宝-上海拉扎斯信息科技有限公司" -> channel 支付宝， merchant 上海拉扎斯…
// income side e.g. "支付宝-张三" / "代发工资-某公司" -> payer after the dash
String channelPart = inside.trim();
String merchant = "";
int dash = indexOfDash(channelPart);
if (dash >= 0) {
merchant = channelPart.substring(dash + 1).trim();
channelPart = channelPart.substring(0, dash).trim();
}
String source;
if (channelPart.contains("支付宝") || inside.contains("支付宝")) source = SRC_ALIPAY;
else if (channelPart.contains("微信")) source = SRC_WECHAT;
else source = SRC_BANK;
if (merchant.isEmpty()) {
// no dash: strip channel words, whatever remains may be the merchant/payer
String rest = inside.replace("消费", "").replace("支付宝", "").replace("微信支付", "")
.replace("微信", "").replace("快捷支付", "").replace("银联", "")
.replace("网联", "").replace("云闪付", "").trim();
if (rest.length() >= 2) merchant = rest;
}
merchant = clean(merchant);

Parsed p = new Parsed();
p.source = source;
p.amountCents = cents;
p.direction = direction;
p.bankNotice = true;
if (!merchant.isEmpty()) {
p.title = merchant;
p.payeeMissing = false;
} else {
p.title = SRC_BANK + direction + (DIR_IN.equals(direction)? "（待填付款方）": "（待填收款方）");
p.payeeMissing = true;
}
p.ts = mon > 0? bankTime(mon, day, hh, mm, postTs): postTs;
p.category = guessCategory(p.title + " " + inside, DIR_IN.equals(direction), p.ts);
p.note = "银行卡动账 · 通知原文：" + raw;
return p;
}

private static int indexOfDash(String s) {
int best = -1;
for (char d: new char[]{'-', '－', '—', '–'}) {
int i = s.indexOf(d);
if (i > 0 && (best < 0 || i < best)) best = i;
}
return best;
}

private static long bankTime(int mon, int day, int hh, int mm, long postTs) {
Calendar ref = Calendar.getInstance();
ref.setTimeInMillis(postTs);
Calendar c = (Calendar) ref.clone();
c.set(Calendar.MONTH, mon - 1);
c.set(Calendar.DAY_OF_MONTH, day);
c.set(Calendar.HOUR_OF_DAY, hh);
c.set(Calendar.MINUTE, mm);
c.set(Calendar.SECOND, 0);
c.set(Calendar.MILLISECOND, 0);
// e.g. notified on Jan 1 about a Dec 31 transaction
if (c.getTimeInMillis() > postTs + 24L * 3600 * 1000) c.add(Calendar.YEAR, -1);
return c.getTimeInMillis();
}

// ---------------- WeChat / Alipay ----------------

/**
* Parse a WeChat or Alipay notification (expense or income).
* @param source SRC_WECHAT or SRC_ALIPAY (from the package name)
* @return Parsed, or null if it isn't a real transaction notification
* (chat preview, pending transfer, marketing, no amount…).
*/
public static Parsed parseWallet(String source, String title, String text, long postTs) {
String ttl = title == null? "": title.trim();
String body = stripGroupPrefix(text == null? "": text);
// body may itself start with "微信支付:" — keep it, keyword search still works
String all = (ttl + " " + body).trim();
if (!isPayment(all)) return null;
if (isNonTransaction(all)) return null;
Long cents = amountCents(all);
if (cents == null || cents <= 0) return null;

boolean income;
Matcher yibi = AMT_YIBI.matcher(all);
if (yibi.find()) {
income = DIR_IN.equals(yibi.group(2));
} else if (hasIncomeSignal(all) &&!hasExpenseSignal(all)) {
income = true;
} else if (hasExpenseSignal(all) &&!hasIncomeSignal(all)) {
income = false;
} else if (hasIncomeSignal(all) && hasExpenseSignal(all)) {
// e.g. "退款¥20.00已到账" vs a payment notice mentioning 收款方：
// arrival words win unless it is clearly a payment confirmation
income =!hasAny(all, "已支付", "支付成功", "付款成功", "已付款");
} else {
// no strong signal: chat/marketing mentioning money — do not record
return null;
}

String name = income? payer(all): payee(all);
Parsed p = new Parsed();
p.source = source;
p.amountCents = cents;
p.direction = income? DIR_IN: DIR_OUT;
p.ts = postTs;
p.bankNotice = false;
if (!name.isEmpty()) {
p.title = name;
p.payeeMissing = false;
} else {
p.payeeMissing = true;
if (SRC_WECHAT.equals(source)) {
p.title = income? "微信收入（待填付款方）": "微信支付（待填收款方）";
} else {
p.title = income? "支付宝收入（待填付款方）": "支付宝支出（待填收款方）";
}
}
p.category = guessCategory(all + " " + p.title, income, postTs);
p.note = "通知原文：" + all;
return p;
}
}
