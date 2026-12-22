import com.kumu.billagg.EntryPageLogic;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
/** v36: custom-category save button + short sub labels.
 *  Fixture: 2026-12-22 screenshots — 添加二级分类（人情社交）no visible
 *  save; entry strip labels "人情社交-..." truncated. */
public class TestV36 {
    static int passed=0, failed=0;
    static void ok(boolean c,String n){ if(c){passed++;System.out.println("PASS "+n);}else{failed++;System.out.println("FAIL "+n);} }
    public static void main(String[] a) throws Exception {
        // short labels, never full stored path
        Map<String,String> none=new HashMap<>();
        ok("红包礼金".equals(EntryPageLogic.subDisplayName(none,"人情社交-红包礼金","红包礼金")),"short 红包礼金");
        ok("请客送礼".equals(EntryPageLogic.subDisplayName(none,"人情社交-礼物","请客送礼")),"short 请客送礼 not stored 礼物");
        ok("份子钱".equals(EntryPageLogic.subDisplayName(none,"人情社交-份子钱","份子钱")),"short 份子钱");
        ok("随礼".equals(EntryPageLogic.subDisplayName(none,"人情社交-随礼","随礼")),"custom 随礼 short");
        Map<String,String> alias=new HashMap<>(); alias.put("人情社交-红包礼金","发红包");
        ok("发红包".equals(EntryPageLogic.subDisplayName(alias,"人情社交-红包礼金","红包礼金")),"alias wins");
        ok("午餐".equals(EntryPageLogic.subDisplayName(null,"餐饮-午餐","")),"fallback strip prefix");
        // every built-in sub label has no path separator
        boolean clean=true;
        for(boolean inc:new boolean[]{false,true})
          for(EntryPageLogic.Group g:EntryPageLogic.displayGroups(inc,"",""))
            for(EntryPageLogic.Sub s:g.subs){
              String l=EntryPageLogic.subDisplayName(none,s.stored,s.name);
              if(l.contains("-")||l.isEmpty()) clean=false;
            }
        ok(clean,"all built-in sub labels short");
        // save enabled logic
        ok(!EntryPageLogic.addSaveEnabled("",false),"empty name save disabled");
        ok(!EntryPageLogic.addSaveEnabled("  ",false),"blank name save disabled");
        ok(EntryPageLogic.addSaveEnabled("随礼",false),"single name save enabled");
        ok(!EntryPageLogic.addSaveEnabled("，,",true),"batch only commas disabled");
        ok(EntryPageLogic.addSaveEnabled("随礼，份子",true),"batch names enabled");
        ok(EntryPageLogic.addSaveEnabled("随礼,份子",true),"batch ascii comma enabled");
        // layout budget: bottom bar + button + top slot fit 360x800, touch>=48
        ok(EntryPageLogic.ADD_SAVE_BTN_DP>=48,"save button touch >=48dp");
        ok(EntryPageLogic.ADD_SAVE_BAR_DP>=EntryPageLogic.ADD_SAVE_BTN_DP+16,"save bar contains button+padding");
        ok(EntryPageLogic.ADD_TOP_SAVE_W_DP>=56,"top save slot wide enough for 保存");
        int used=56+24+64+48+60+EntryPageLogic.ADD_SAVE_BAR_DP; // topbar+parent+name+batch+search+bar
        ok(800-used>=240,"icon area still >=240dp on 800dp screen");
        ok(EntryPageLogic.subStripCellDp("红包礼金")>=80,"strip cell fits 4-char label");
        ok(EntryPageLogic.subStripCellDp("随礼")>=64,"strip cell min");
        ok(EntryPageLogic.subStripCellDp("很长很长的子类名称啊")<=120,"strip cell capped, scrolls");
        // icon defaults relevant, not 餐饮碗 for 人情社交
        ok("人情".equals(EntryPageLogic.iconGroupForCategory("人情社交",false)),"人情社交 icon group 人情");
        ok("redpacket".equals(EntryPageLogic.defaultIconForCategory("人情社交",false)),"人情社交 default 红包 icon");
        ok(!"meal".equals(EntryPageLogic.defaultIconForCategory("人情社交",false)),"not 餐饮碗");
        ok("餐饮".equals(EntryPageLogic.iconGroupForCategory("三餐",false)),"三餐 icon group 餐饮");
        ok("校园".equals(EntryPageLogic.iconGroupForCategory("学习教育",false)),"学习 icon group 校园");
        ok("收入".equals(EntryPageLogic.iconGroupForCategory(null,true)),"income default group");
        // custom save -> visible in groups (entry grid source) + dup
        String text=EntryPageLogic.addCustom("","人情社交","随礼","redpacket");
        ok(text!=null,"add 随礼 saves");
        boolean seen=false;
        for(EntryPageLogic.Group g:EntryPageLogic.displayGroups(false,text,""))
          if(g.name.equals("人情社交")) for(EntryPageLogic.Sub s:g.subs)
            if(s.name.equals("随礼")&&s.stored.equals("人情社交-随礼")) seen=true;
        ok(seen,"随礼 visible in entry groups after save");
        ok(EntryPageLogic.addCustom(text,"人情社交","随礼","gift")==null,"dup custom rejected");
        String batch=text;
        for(String n:EntryPageLogic.parseBatchNames("乔迁，升学")) batch=EntryPageLogic.addCustom(batch,"人情社交",n,"gift");
        int cnt=0;
        for(EntryPageLogic.Group g:EntryPageLogic.displayGroups(false,batch,""))
          if(g.name.equals("人情社交")) cnt=g.subs.size();
        ok(cnt>=6,"batch add both visible");
        String first=EntryPageLogic.addCustom("","新一级","","other");
        boolean gseen=false;
        for(EntryPageLogic.Group g:EntryPageLogic.displayGroups(false,first,"")) if(g.name.equals("新一级")) gseen=true;
        ok(gseen,"custom first-level visible");
        // source wiring audit
        String main=new String(Files.readAllBytes(Paths.get("app/src/main/java/com/kumu/billagg/MainActivity.java")),StandardCharsets.UTF_8);
        ok(main.contains("bottom fixed save bar"),"bottom save bar wired");
        ok(main.contains("先填名称，再保存"),"empty-name hint on button");
        ok(main.contains("updateAddSaveButtons"),"save state sync wired");
        ok(main.contains("ADD_TOP_SAVE_W_DP"),"top save widened");
        ok(main.contains("分类管理（自定义）"),"entry wording 分类管理（自定义）");
        ok(main.contains("+ 添加一级分类"),"add first-level button visible");
        ok(main.contains("+ 添加子类"),"add sub button visible");
        ok(main.contains("subDisplayName"),"short label wired");
        ok(main.contains("iconGroupForCategory"),"relevant icon group wired");
        ok(main.contains("聚合账单 v37"),"about v36");
        String manifest=new String(Files.readAllBytes(Paths.get("app/src/main/AndroidManifest.xml")),StandardCharsets.UTF_8);
        ok(manifest.contains("versionCode=\"37\""),"version 36");
        ok(manifest.contains("versionName=\"37.0\""),"versionName 36.0");
        String build=new String(Files.readAllBytes(Paths.get("build.sh")),StandardCharsets.UTF_8);
        ok(build.contains("BillAgg-v37.apk")&&build.contains("--version-code 37"),"build v36");
        System.out.println("TestV36: "+passed+" passed, "+failed+" failed");
        if(failed>0) System.exit(1);
    }
}
