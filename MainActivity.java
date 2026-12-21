package com.efhasni.app;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final String BLUE = "#4776FF", BG = "#091226", PANEL = "#142342", MUTED = "#A9B7D2";
    private BluetoothAdapter adapter;
    private BluetoothSocket socket;
    private InputStream in;
    private OutputStream out;
    private ExecutorService worker = Executors.newSingleThreadExecutor();
    private Handler handler = new Handler(Looper.getMainLooper());
    private TextView status, rpm, speed, coolant, voltage, codes, log;
    private Spinner devices;
    private Button connectBtn;
    private volatile boolean polling = false;
    private final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        adapter = BluetoothAdapter.getDefaultAdapter();
        buildUi();
        requestBtPermission();
        refreshDevices();
    }

    private int dp(float v) { return (int)(v * getResources().getDisplayMetrics().density + .5f); }
    private TextView text(String s, int size, String color, boolean bold) {
        TextView t = new TextView(this); t.setText(s); t.setTextSize(size); t.setTextColor(Color.parseColor(color));
        if (bold) t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return t;
    }
    private LinearLayout column() { LinearLayout l = new LinearLayout(this); l.setOrientation(1); return l; }
    private LinearLayout row() { LinearLayout l = new LinearLayout(this); l.setOrientation(0); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    private GradientDrawable bg(String color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(Color.parseColor(color)); d.setCornerRadius(dp(radius)); return d;
    }
    private void buildUi() {
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(Color.parseColor(BG));
        LinearLayout page = column(); page.setPadding(dp(16), dp(22), dp(16), dp(30)); scroll.addView(page);
        LinearLayout header = row();
        TextView mark = text("ف", 26, "#FFFFFF", true); mark.setGravity(Gravity.CENTER); mark.setBackground(bg(BLUE, 15));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(52), dp(52)); mp.setMargins(0,0,dp(12),0); header.addView(mark, mp);
        LinearLayout titles = column(); titles.addView(text("افحصني", 25, "#FFFFFF", true)); titles.addView(text("فحص سيارتك يبدأ من هنا", 12, MUTED, false)); header.addView(titles);
        page.addView(header);
        page.addView(cardTitle("الاتصال بجهاز OBD2"));
        status = text("غير متصل — شغّل السيارة أو افتح السويتش", 13, MUTED, false);
        addCard(page, status);
        devices = new Spinner(this);
        addCard(page, devices);
        LinearLayout actions = row();
        connectBtn = button("اتصال", BLUE); actions.addView(connectBtn, weight());
        Button refresh = button("تحديث الأجهزة", "#263B63"); LinearLayout.LayoutParams rp = weight(); rp.setMargins(dp(8),0,0,0); actions.addView(refresh, rp);
        page.addView(actions);
        connectBtn.setOnClickListener(v -> connectSelected());
        refresh.setOnClickListener(v -> refreshDevices());

        page.addView(cardTitle("البيانات الحية"));
        LinearLayout metrics = new LinearLayout(this); metrics.setOrientation(1);
        LinearLayout r1 = row(); rpm = metric("RPM", "—"); speed = metric("السرعة km/h", "—"); r1.addView(rpm, weight()); r1.addView(speed, weight()); metrics.addView(r1);
        LinearLayout r2 = row(); coolant = metric("حرارة المحرك °C", "—"); voltage = metric("جهد البطارية V", "—"); r2.addView(coolant, weight()); r2.addView(voltage, weight()); metrics.addView(r2);
        addCard(page, metrics);
        LinearLayout liveBtns = row();
        Button start = button("بدء القراءة الحية", BLUE); liveBtns.addView(start, weight());
        Button stop = button("إيقاف", "#263B63"); LinearLayout.LayoutParams sp = weight(); sp.setMargins(dp(8),0,0,0); liveBtns.addView(stop, sp);
        page.addView(liveBtns);
        start.setOnClickListener(v -> startPolling()); stop.setOnClickListener(v -> polling = false);

        page.addView(cardTitle("أكواد الأعطال"));
        codes = text("لم تتم قراءة الأكواد بعد.", 13, "#DCE6F7", false);
        addCard(page, codes);
        LinearLayout codeBtns = row();
        Button read = button("قراءة الأكواد", BLUE); codeBtns.addView(read, weight());
        Button clear = button("مسح الأكواد", "#9B3C52"); LinearLayout.LayoutParams cp = weight(); cp.setMargins(dp(8),0,0,0); codeBtns.addView(clear, cp);
        page.addView(codeBtns);
        read.setOnClickListener(v -> readCodes()); clear.setOnClickListener(v -> clearCodes());

        page.addView(cardTitle("سجل الاتصال"));
        log = text("جاهز. اربط محول OBDII من قائمة أجهزة Bluetooth المقترنة أولاً.", 11, MUTED, false);
        addCard(page, log);
        TextView disclaimer = text("تنبيه: هذه نسخة أولية تقرأ بيانات OBD-II العامة المدعومة من المحول والسيارة. لا تدعم بعد جميع وحدات Toyota/Lexus مثل ABS وSRS والقير، ولا تنفذ اختبارات تشغيلية ثنائية الاتجاه.", 11, "#F2C77A", false);
        disclaimer.setPadding(dp(12),dp(12),dp(12),dp(12)); disclaimer.setBackground(bg("#382F20", 12));
        page.addView(disclaimer);
        setContentView(scroll);
    }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, -2, 1); }
    private TextView cardTitle(String s) { TextView t = text(s, 17, "#FFFFFF", true); t.setPadding(0,dp(22),0,dp(9)); return t; }
    private void addCard(LinearLayout parent, View child) {
        LinearLayout c = column(); c.setPadding(dp(14),dp(13),dp(14),dp(13)); c.setBackground(bg(PANEL,17));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1,-2); p.bottomMargin=dp(8); c.addView(child); parent.addView(c,p);
    }
    private TextView metric(String label, String value) {
        LinearLayout box = column(); box.setPadding(dp(12),dp(13),dp(8),dp(13)); box.setBackground(bg("#1B3157",13));
        TextView a=text(label,11,MUTED,false), b=text(value,23,"#FFFFFF",true); box.addView(a); box.addView(b);
        box.setTag(b); LinearLayout.LayoutParams p=weight(); p.setMargins(dp(3),dp(3),dp(3),dp(3)); box.setLayoutParams(p); return b;
    }
    private Button button(String s, String color) {
        Button b = new Button(this); b.setText(s); b.setTextColor(Color.WHITE); b.setTextSize(12); b.setAllCaps(false);
        b.setBackground(bg(color,12)); return b;
    }
    private void requestBtPermission() {
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 44);
    }
    private boolean permitted() {
        return Build.VERSION.SDK_INT < 31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }
    private void refreshDevices() {
        if (adapter == null) { status.setText("هذا الجهاز لا يدعم Bluetooth."); return; }
        if (!permitted()) { requestBtPermission(); return; }
        if (!adapter.isEnabled()) { status.setText("فعّل Bluetooth من إعدادات الهاتف."); return; }
        List<BluetoothDevice> found = new ArrayList<>();
        try { found.addAll(adapter.getBondedDevices()); } catch (SecurityException e) { status.setText("اسمح للتطبيق بالوصول إلى Bluetooth."); return; }
        List<String> labels = new ArrayList<>();
        for (BluetoothDevice d : found) labels.add((d.getName()==null?"جهاز Bluetooth":d.getName())+"  •  "+d.getAddress());
        if (labels.isEmpty()) labels.add("لا توجد أجهزة مقترنة — اقترن بـ OBDII من إعدادات Bluetooth");
        ArrayAdapter<String> a = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); devices.setAdapter(a);
        devices.setTag(found);
    }
    private void connectSelected() {
        if (!permitted()) { requestBtPermission(); return; }
        if (socket != null && socket.isConnected()) { disconnect(); return; }
        Object tag = devices.getTag();
        if (!(tag instanceof List) || ((List<?>)tag).isEmpty()) { status.setText("اقرن جهاز OBDII من إعدادات Bluetooth أولاً ثم اضغط تحديث."); return; }
        int pos = devices.getSelectedItemPosition();
        List<BluetoothDevice> list = (List<BluetoothDevice>)tag;
        if (pos < 0 || pos >= list.size()) return;
        BluetoothDevice device = list.get(pos);
        status.setText("جارٍ الاتصال بـ "+device.getName()+" ...");
        worker.execute(() -> {
            try {
                BluetoothSocket s = device.createRfcommSocketToServiceRecord(SPP);
                s.connect(); socket=s; in=s.getInputStream(); out=s.getOutputStream();
                String init = command("ATZ",1800)+"\n"+command("ATE0",700)+"\n"+command("ATL0",500)+"\n"+command("ATS0",500)+"\n"+command("ATH0",500)+"\n"+command("ATSP0",1000);
                handler.post(() -> { status.setText("متصل بالمحول: "+device.getName()); connectBtn.setText("قطع الاتصال"); appendLog("تم الاتصال وتهيئة ELM327."); });
            } catch (Exception e) { closeSocket(); handler.post(() -> { status.setText("فشل الاتصال. تأكد من الاقتران وقرب المحول."); appendLog("خطأ اتصال: "+e.getMessage()); }); }
        });
    }
    private synchronized String command(String cmd, int timeout) throws Exception {
        if (socket == null || !socket.isConnected()) throw new Exception("غير متصل");
        out.write((cmd+"\r").getBytes(StandardCharsets.US_ASCII)); out.flush();
        StringBuilder sb=new StringBuilder(); long end=System.currentTimeMillis()+timeout;
        while(System.currentTimeMillis()<end) {
            while(in.available()>0) { int x=in.read(); if(x<0) break; char c=(char)x; if(c=='>') return sb.toString().replace("\r"," ").replace("\n"," ").trim(); sb.append(c); }
            Thread.sleep(25);
        }
        return sb.toString().replace("\r"," ").replace("\n"," ").trim();
    }
    private void disconnect() { polling=false; worker.execute(() -> { closeSocket(); handler.post(() -> { status.setText("تم فصل الجهاز."); connectBtn.setText("اتصال"); }); }); }
    private void closeSocket() { try { if(socket!=null) socket.close(); } catch(Exception ignored){} socket=null; in=null; out=null; }
    private void startPolling() {
        if(socket==null || !socket.isConnected()) { status.setText("اتصل بجهاز OBDII أولاً."); return; }
        if(polling) return; polling=true;
        worker.execute(() -> {
            while(polling && socket!=null && socket.isConnected()) {
                try {
                    String r1=command("010C",900), r2=command("010D",900), r3=command("0105",900), r4=command("ATRV",700);
                    final String a=decode(r1,"410C",2), b=decode(r2,"410D",1), c=decode(r3,"4105",1), d=volts(r4);
                    handler.post(() -> { rpm.setText(a.equals("--")?"—":a); speed.setText(b.equals("--")?"—":b); coolant.setText(c.equals("--")?"—":c); voltage.setText(d); });
                } catch(Exception e) { handler.post(() -> appendLog("تعذرت قراءة البيانات: "+e.getMessage())); polling=false; }
                try { Thread.sleep(700); } catch(InterruptedException ignored) {}
            }
        });
    }
    private String decode(String raw, String header, int type) {
        String hex=raw.toUpperCase().replaceAll("[^0-9A-F]","");
        int i=hex.indexOf(header); if(i<0 || hex.length()<i+header.length()+2) return "--";
        try { int A=Integer.parseInt(hex.substring(i+header.length(),i+header.length()+2),16);
            if(type==2 && hex.length()>=i+header.length()+4) { int B=Integer.parseInt(hex.substring(i+header.length()+2,i+header.length()+4),16); return String.valueOf((A*256+B)/4); }
            return String.valueOf(type==1 && header.equals("4105") ? A-40 : A);
        } catch(Exception e) { return "--"; }
    }
    private String volts(String s) { java.util.regex.Matcher m=java.util.regex.Pattern.compile("([0-9]+\\.[0-9]+)V").matcher(s); return m.find()?m.group(1):s; }
    private void readCodes() {
        if(socket==null || !socket.isConnected()) { status.setText("اتصل بالجهاز أولاً."); return; }
        worker.execute(() -> { try {
            String raw=command("03",1800); String parsed=parseCodes(raw);
            handler.post(() -> codes.setText(parsed));
        } catch(Exception e) { handler.post(() -> codes.setText("تعذرت قراءة الأكواد: "+e.getMessage())); }});
    }
    private String parseCodes(String raw) {
        String h=raw.toUpperCase().replaceAll("[^0-9A-F]","");
        int i=h.indexOf("43"); if(i<0) return "لا توجد أكواد مؤكدة في استجابة Mode 03 أو أن المحول لم يرجع استجابة مفهومة.\nالاستجابة: "+raw;
        StringBuilder b=new StringBuilder(); String data=h.substring(i+2);
        for(int p=0;p+4<=data.length();p+=4) {
            String pair=data.substring(p,p+4); if(pair.equals("0000")) continue;
            try { int x=Integer.parseInt(pair.substring(0,2),16), y=Integer.parseInt(pair.substring(2),16);
                int type=(x&0xC0)>>6; char[] prefix={'P','C','B','U'}; String code=""+prefix[type]+((x&0x30)>>4)+(x&0x0F)+String.format(Locale.US,"%02X",y);
                b.append(code).append('\n');
            } catch(Exception ignored){}
        }
        return b.length()==0?"لم تظهر أكواد في الرد.":b.toString();
    }
    private void clearCodes() {
        if(socket==null || !socket.isConnected()) { status.setText("اتصل بالجهاز أولاً."); return; }
        new android.app.AlertDialog.Builder(this).setTitle("مسح أكواد الأعطال؟")
          .setMessage("سيتم إرسال أمر مسح أكواد الانبعاثات OBD-II وقد تنطفئ اللمبة مؤقتًا ثم تعود إذا بقي العطل. احفظ الأكواد أولاً.")
          .setNegativeButton("إلغاء",null).setPositiveButton("مسح", (d,w) -> worker.execute(() -> {
              try { String result=command("04",1200); handler.post(() -> { codes.setText("تم إرسال أمر المسح.\n"+result); appendLog("أُرسل أمر مسح الأكواد."); }); }
              catch(Exception e){ handler.post(() -> appendLog("فشل المسح: "+e.getMessage())); }
          })).show();
    }
    private void appendLog(String s) { log.setText(s+"\n"+log.getText()); }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g) { super.onRequestPermissionsResult(r,p,g); if(r==44) refreshDevices(); }
    @Override protected void onDestroy() { polling=false; closeSocket(); worker.shutdownNow(); super.onDestroy(); }
}
