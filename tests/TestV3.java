import com.kumu.billagg.CardParser;
import com.kumu.billagg.MergeLogic;
import com.kumu.billagg.NotifParser;
import com.kumu.billagg.StatsLogic;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

/**
* v3 tests on the user's REAL calibration samples (screenshots, 2026-12-12).
*/
public class TestV3 {
static int pass = 0, fail = 0;
static SimpleDateFormat F = new SimpleDateFormat("yyyy-MM-dd HH:mm");

static void check(String name, boolean cond) {
if (cond) { pass++; System.out.println("PASS " + name);}
else { fail++; System.out.println("FAIL " + name);}
}
static void eq(String name, Object exp, Object act) {
boolean ok = exp == null? act == null: exp.equals(act);
if (!ok) System.out.println(" expected=" + exp + " actual=" + act);
check(name, ok);
}
static long ts(int y, int mon, int d, int h, int min) {
Calendar c = Calendar.getInstance();
c.set(y, mon - 1, d, h, min, 0);
c.set(Calendar.MILLISECOND, 0);
return c.getTimeInMillis();
}

public static void main(String[] args) {
// ---------- SAMPLE 1: WeChat notification ----------
long wxTs = ts(2026, 12, 10, 16, 55);
NotifParser.Parsed wx = NotifParser.parseWallet(
NotifParser.SRC_WECHAT, "微信支付", "[5条]微信支付: 已支付¥9.90", wxTs);
check("S1 parsed", wx!= null);
eq("S1 amount 9.90", 990L, wx.amountCents);
eq("S1 direction", "支出", wx.direction);
eq("S1 source", "微信", wx.source);
eq("S1 title 待填", "微信支付（待填收款方）", wx.title);
eq("S1 payeeMissing", true, wx.payeeMissing);
eq("S1 ts = post time", wxTs, wx.ts);

// [N条] stripping + variants
eq("strip [5条]", "微信支付: 已支付¥9.90",
NotifParser.stripGroupPrefix("[5条]微信支付: 已支付¥9.90"));
eq("strip ", "已支付¥1.00", NotifParser.stripGroupPrefix("已支付¥1.00"));
eq("strip none", "已支付¥1.00", NotifParser.stripGroupPrefix("已支付¥1.00"));
NotifParser.Parsed wx2 = NotifParser.parseWallet(
NotifParser.SRC_WECHAT, "微信支付", "支付成功 ¥12.00", wxTs);
eq("S1 variant 支付成功 amount", 1200L, wx2.amountCents);
eq("S1 variant title", "微信支付（待填收款方）", wx2.title);
NotifParser.Parsed wx3 = NotifParser.parseWallet(
NotifParser.SRC_WECHAT, "微信支付", "付款成功，你已向第二餐厅一楼付款¥12.00", wxTs);
eq("S1 with payee amount", 1200L, wx3.amountCents);
eq("S1 with payee title", "第二餐厅一楼", wx3.title);

// ---------- SAMPLE 2: Alipay notification + coupon trap ----------
long aliTs = ts(2026, 12, 11, 10, 28);
NotifParser.Parsed ali = NotifParser.parseWallet(
NotifParser.SRC_ALIPAY, "交易提醒", "你有一笔6.81元的支出，点击领6元话费券。", aliTs);
check("S2 parsed", ali!= null);
eq("S2 amount 6.81 not coupon 6", 681L, ali.amountCents);
eq("S2 direction", "支出", ali.direction);
eq("S2 source", "支付宝", ali.source);
eq("S2 title 待填", "支付宝支出（待填收款方）", ali.title);
eq("coupon trap amountCents()", 681L,
NotifParser.amountCents("交易提醒 你有一笔6.81元的支出，点击领6元话费券。"));
eq("coupon only -> null", null, NotifParser.amountCents("点击领6元话费券"));
eq("coupon after real amount", 2000L,
NotifParser.amountCents("你有一笔20.00元的支出，送5元红包"));

// ---------- SAMPLE 3: bank 动账通知 (same tx as S2, with payee) ----------
String bankText = "尾号1234卡12月11日10:28支出(消费支付宝-上海拉扎斯信息科技有限公司)6.81元。请点击查…";
check("S3 isBankNotice", NotifParser.isBankNotice("动账通知", bankText));
check("S3 random notif not bank",!NotifParser.isBankNotice("新闻", "今日头条推荐"));
NotifParser.Parsed bank = NotifParser.parseBank("动账通知", bankText, aliTs);
check("S3 parsed", bank!= null);
eq("S3 amount", 681L, bank.amountCents);
eq("S3 direction", "支出", bank.direction);
eq("S3 source attributed 支付宝", "支付宝", bank.source);
eq("S3 title merchant", "上海拉扎斯信息科技有限公司", bank.title);
eq("S3 time from text", "2026-12-11 10:28", F.format(new Date(bank.ts)));
eq("S3 category 餐饮-外卖 (拉扎斯)", "餐饮-外卖", bank.category); // v7 two-level (was 餐饮)
check("S3 note says 银行卡动账", bank.note.contains("银行卡动账"));
eq("S3 payeeMissing", false, bank.payeeMissing);

// bank variants: 微信 channel, unknown channel -> 银行卡 source, income
NotifParser.Parsed bankWx = NotifParser.parseBank("动账通知",
"尾号9876卡12月11日12:00支出(消费微信支付-某餐厅)15.50元", aliTs);
eq("bank 微信 channel source", "微信", bankWx.source);
eq("bank 微信 merchant", "某餐厅", bankWx.title);
NotifParser.Parsed bankOther = NotifParser.parseBank("动账通知",
"尾号9876卡12月11日12:00支出(快捷支付-某超市)30.00元", aliTs);
eq("bank unknown channel source 银行卡", "银行卡", bankOther.source);
eq("bank unknown merchant", "某超市", bankOther.title);
NotifParser.Parsed bankIn = NotifParser.parseBank("动账通知",
"尾号9876卡12月11日09:00收入(银联-工资代发)5000.00元", aliTs);
eq("bank income direction", "收入", bankIn.direction);
eq("bank income amount", 500000L, bankIn.amountCents);

// ---------- MERGE RULE: S2 + S3 are ONE transaction ----------
// order 1: Alipay placeholder first, bank merchant second
List<MergeLogic.Entry> store1 = new ArrayList<>();
eq("merge1 insert ali", MergeLogic.Result.INSERTED,
MergeLogic.apply(store1, ali.toEntry()));
eq("merge1 bank merges", MergeLogic.Result.MERGED_UPDATED,
MergeLogic.apply(store1, bank.toEntry()));
eq("merge1 one entry", 1, store1.size());
eq("merge1 title merchant", "上海拉扎斯信息科技有限公司", store1.get(0).title);
eq("merge1 amount", 681L, store1.get(0).amountCents);
check("merge1 note keeps both", store1.get(0).note.contains("银行卡动账")
&& store1.get(0).note.contains("交易提醒"));

// order 2: bank merchant first, Alipay placeholder second
List<MergeLogic.Entry> store2 = new ArrayList<>();
eq("merge2 insert bank", MergeLogic.Result.INSERTED,
MergeLogic.apply(store2, bank.toEntry()));
// alipay notification arrives 2 minutes later
NotifParser.Parsed aliLate = NotifParser.parseWallet(NotifParser.SRC_ALIPAY,
"交易提醒", "你有一笔6.81元的支出，点击领6元话费券。", aliTs + 2 * 60 * 1000);
eq("merge2 ali skipped", MergeLogic.Result.SKIPPED_HAS_MERCHANT,
MergeLogic.apply(store2, aliLate.toEntry()));
eq("merge2 one entry", 1, store2.size());
eq("merge2 title merchant", "上海拉扎斯信息科技有限公司", store2.get(0).title);

// merge window / amount / source guards
List<MergeLogic.Entry> store3 = new ArrayList<>();
MergeLogic.apply(store3, ali.toEntry());
NotifParser.Parsed bankLate = NotifParser.parseBank("动账通知",
"尾号1234卡12月11日11:30支出(消费支付宝-上海拉扎斯信息科技有限公司)6.81元", aliTs);
eq("merge >20min does not merge", MergeLogic.Result.INSERTED,
MergeLogic.apply(store3, bankLate.toEntry()));
eq("merge >20min two entries", 2, store3.size());

List<MergeLogic.Entry> store4 = new ArrayList<>();
// meal-card entry must never be a merge candidate
store4.add(new MergeLogic.Entry("饭卡", 681, "支出", "第二餐厅一楼-扫码支付", aliTs, "餐饮", ""));
eq("meal card not merged into", MergeLogic.Result.INSERTED,
MergeLogic.apply(store4, bank.toEntry()));
eq("meal card + bank both kept", 2, store4.size());

// exact repost dedup
List<MergeLogic.Entry> store5 = new ArrayList<>();
MergeLogic.apply(store5, wx.toEntry());
eq("exact repost duplicate", MergeLogic.Result.DUPLICATE,
MergeLogic.apply(store5, wx.toEntry()));
eq("repost one entry", 1, store5.size());

// ---------- SAMPLE 4: meal-card bill page (today = 2026-12-12) ----------
long now = ts(2026, 12, 12, 20, 45);
// summary header excluded
check("S4 summary excluded", CardParser.normalize("支出", "-175.70", "",
"", "本月\n支出 ¥175.70\n收入 ¥200.00", now) == null);

String[][] rows = {
{"第二餐厅一楼-扫码支付", "-12.00", "二维码支付", "今天 19:19"},
{"微信支付转账", "+100.00", "充值", "今天 19:18"},
{"第二餐厅一楼-扫码支付", "-13.00", "二维码支付", "12-10 15:40"},
{"第二餐厅一楼-扫码支付", "-13.00", "二维码支付", "12-09 20:03"},
{"第一餐厅一楼-扫码支付", "-4.00", "二维码支付", "12-09 13:12"},
{"第一餐厅一楼-扫码支付", "-10.00", "二维码支付", "12-09 13:12"},
{"第二餐厅一楼-扫码支付", "-1.50", "二维码支付", "12-08 17:37"},
{"第二餐厅一楼-扫码支付", "-12.00", "二维码支付", "12-08 12:26"},
{"第二餐厅一楼-扫码支付", "-8.50", "二维码支付", "12-08 09:13"},
{"第一餐厅一楼-扫码支付", "-4.00", "二维码支付", "12-04 12:25"},
{"第一餐厅一楼-扫码支付", "-10.00", "二维码支付", "12-04 12:24"},
};
List<CardParser.Entry> entries = new ArrayList<>();
for (String[] r: rows) {
String raw = r[0] + "\n" + r[1] + "\n" + r[2] + "\n" + r[3];
CardParser.Entry e = CardParser.normalize(r[0], r[1], r[2], r[3], raw, now);
check("S4 kept " + r[3] + " " + r[1], e!= null);
if (e!= null) entries.add(e);
}
eq("S4 all 11 kept", 11, entries.size());
eq("S4 今天 -> 2026-12-12", "2026-12-12 19:19", F.format(new Date(entries.get(0).ts)));
eq("S4 recharge category", "充值", entries.get(1).category);
eq("S4 recharge income", true, entries.get(1).income);
eq("S4 recharge amount", 10000L, entries.get(1).amountCents);
// same-minute pair both survive (different dedup keys)
String k1 = MergeLogic.dedupKey("饭卡", entries.get(4).ts, entries.get(4).amountCents, entries.get(4).title);
String k2 = MergeLogic.dedupKey("饭卡", entries.get(5).ts, entries.get(5).amountCents, entries.get(5).title);
check("S4 same-minute -4/-10 distinct keys",!k1.equals(k2));
// two -13.00 on different days distinct
String k3 = MergeLogic.dedupKey("饭卡", entries.get(2).ts, entries.get(2).amountCents, entries.get(2).title);
String k4 = MergeLogic.dedupKey("饭卡", entries.get(3).ts, entries.get(3).amountCents, entries.get(3).title);
check("S4 -13 different days distinct keys",!k3.equals(k4));

// ---------- 充值不计收支 (stats) ----------
List<MergeLogic.Entry> statEntries = new ArrayList<>();
for (CardParser.Entry e: entries) {
statEntries.add(new MergeLogic.Entry("饭卡", e.amountCents,
e.income? "收入": "支出", e.title, e.ts, e.category, e.note));
}
StatsLogic.Stats st = StatsLogic.compute(statEntries, ts(2026, 12, 1, 0, 0));
eq("stats totalOut = meals 88.00", 8800L, st.totalOut);
eq("stats totalIn excludes recharge", 0L, st.totalIn);
eq("stats recharge separate 100.00", 10000L, st.recharge);
eq("stats 饭卡 out", 8800L, st.bySource.get("饭卡")[0]);
eq("stats 饭卡 in excludes recharge", 0L, st.bySource.get("饭卡")[1]);
check("stats category has no 充值",!st.outByCategory.containsKey("充值"));
eq("stats 餐饮 category", 8800L, st.outByCategory.get("三餐"));

// recharge expense-side also excluded from totals
List<MergeLogic.Entry> stat2 = new ArrayList<>(statEntries);
stat2.add(new MergeLogic.Entry("微信", 10000, "支出", "校园卡充值", now, "充值", ""));
StatsLogic.Stats st2 = StatsLogic.compute(stat2, ts(2026, 12, 1, 0, 0));
eq("stats recharge expense excluded", 8800L, st2.totalOut);
eq("stats recharge still 100 (income side)", 10000L, st2.recharge);

System.out.println("\nRESULT: pass=" + pass + " fail=" + fail);
if (fail > 0) System.exit(1);
}
}
