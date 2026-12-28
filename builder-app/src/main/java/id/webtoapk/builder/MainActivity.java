package id.webtoapk.builder;

import android.app.*;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.security.keystore.*;
import android.text.*;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import androidx.core.content.FileProvider;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public class MainActivity extends Activity {
    static final String TEMPLATE_REPO_URL = "https://github.com/rabithahulumiyyah/web-to-apk";
    SharedPreferences prefs;
    FrameLayout content;
    LinearLayout navBar;
    int tab = 0;
    boolean dark;
    int bg, card, ink, muted, teal, lime, line, danger;
    EditText linkIn, nameIn, iconIn, packageIn, versionIn, ownerIn, repoIn, tokenIn, clientIdIn;
    TextView statusChip, previewName, previewDomain, buildStatus, buildDetail, connStatus;
    ImageView previewIcon;
    LinearLayout timelineBox, resultBox, historyBox;
    String themeColor = "#0B3D36";
    volatile boolean building = false;
    volatile long currentRunId = -1;
    volatile String currentRunUrl = "";
    JSONObject currentBuild;
    ExecutorService exec = Executors.newCachedThreadPool();
    Handler main = new Handler(Looper.getMainLooper());

    int dp(int v){ return Math.round(v * getResources().getDisplayMetrics().density); }
    GradientDrawable round(int color,int radius,int stroke,int strokeColor){
        GradientDrawable g=new GradientDrawable(); g.setColor(color); g.setCornerRadius(dp(radius));
        if(stroke>0) g.setStroke(dp(stroke),strokeColor); return g;
    }
    TextView tv(String s,int sp,int color,boolean bold){
        TextView t=new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if(bold) t.setTypeface(Typeface.DEFAULT_BOLD); t.setLineSpacing(0,1.12f); return t;
    }
    LinearLayout col(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row(){ LinearLayout l=new LinearLayout(this); l.setOrientation(LinearLayout.HORIZONTAL); l.setGravity(Gravity.CENTER_VERTICAL); return l; }
    LinearLayout cardBox(){
        LinearLayout l=col(); l.setPadding(dp(18),dp(18),dp(18),dp(18));
        l.setBackground(round(card,24,1,line));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.setMargins(0,0,0,dp(14)); l.setLayoutParams(p); return l;
    }
    EditText input(String hint,String value,int type){
        EditText e=new EditText(this); e.setHint(hint); e.setText(value==null?"":value); e.setTextSize(15); e.setTextColor(ink);
        e.setHintTextColor(muted); e.setSingleLine(true); e.setInputType(type);
        e.setPadding(dp(14),dp(12),dp(14),dp(12)); e.setBackground(round(dark?0xFF12211D:0xFFF7F3E8,16,1,line));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2); p.setMargins(0,dp(6),0,dp(10)); e.setLayoutParams(p); return e;
    }
    Button btn(String s,boolean primary){
        Button b=new Button(this); b.setText(s); b.setTextSize(15); b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD); b.setTextColor(primary?0xFF0B241F:teal);
        b.setBackground(round(primary?lime:card,18,primary?0:1,line));
        b.setPadding(dp(16),dp(12),dp(16),dp(12));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(52)); p.setMargins(0,dp(6),0,dp(6)); b.setLayoutParams(p); return b;
    }
    Button smallBtn(String s){
        Button b=btn(s,false); LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1); p.setMargins(dp(4),dp(6),dp(4),dp(6)); b.setLayoutParams(p); return b;
    }
    void toast(String s){ Toast.makeText(this,s,Toast.LENGTH_LONG).show(); }
    void alert(String title,String msg){
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("Mengerti",null).show();
    }

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        prefs=getSharedPreferences("webtoapk",MODE_PRIVATE);
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        bg=dark?0xFF0A1512:0xFFF3EFE2; card=dark?0xFF14241F:0xFFFFFFFF; ink=dark?0xFFF2F5EA:0xFF14231E;
        muted=dark?0xFFA9B8AE:0xFF5D6E64; teal=dark?0xFF7FD1BE:0xFF0B3D36; lime=0xFFB7E26B; line=dark?0xFF29443B:0xFFDCE3D2; danger=0xFFB3261E;
        LinearLayout root=col(); root.setBackgroundColor(bg);
        content=new FrameLayout(this);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        navBar=row(); navBar.setPadding(dp(10),dp(6),dp(10),dp(10)); navBar.setBackgroundColor(card);
        root.addView(navBar,new LinearLayout.LayoutParams(-1,-2));
        setContentView(root);
        if(Build.VERSION.SDK_INT>=33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},7);
        showTab(prefs.getString("token_enc","").isEmpty()?2:0);
    }

    void showTab(int t){
        tab=t; content.removeAllViews(); navBar.removeAllViews();
        String[] labels={"Buat","Riwayat","Pengaturan"};
        for(int i=0;i<3;i++){
            final int idx=i; Button b=new Button(this); b.setText(labels[i]); b.setAllCaps(false); b.setTextSize(14);
            b.setTypeface(i==tab?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            b.setTextColor(i==tab?0xFF0B241F:muted); b.setBackground(round(i==tab?lime:card,16,0,0));
            b.setOnClickListener(v->showTab(idx));
            navBar.addView(b,new LinearLayout.LayoutParams(0,dp(50),1));
        }
        ScrollView sv=new ScrollView(this); sv.setFillViewport(true);
        LinearLayout page=col(); page.setPadding(dp(18),dp(20),dp(18),dp(24)); sv.addView(page);
        content.addView(sv);
        if(tab==0) buildCreate(page); else if(tab==1) buildHistory(page); else buildSettings(page);
    }

    LinearLayout header(LinearLayout page,String title,String sub){
        LinearLayout h=row();
        TextView logo=tv("◧",30,teal,true); logo.setGravity(Gravity.CENTER); logo.setBackground(round(lime,16,0,0));
        h.addView(logo,new LinearLayout.LayoutParams(dp(52),dp(52)));
        LinearLayout tx=col(); tx.setPadding(dp(12),0,0,0);
        tx.addView(tv(title,26,ink,true)); tx.addView(tv(sub,14,muted,false));
        h.addView(tx,new LinearLayout.LayoutParams(0,-2,1)); page.addView(h);
        Space sp=new Space(this); page.addView(sp,new LinearLayout.LayoutParams(-1,dp(16)));
        return h;
    }

    boolean connected(){ return !loadToken().isEmpty() && !prefs.getString("owner","").isEmpty() && !prefs.getString("repo","").isEmpty(); }

    void buildCreate(LinearLayout page){
        header(page,"Web to APK","Tempel link. Jadi aplikasi.");
        statusChip=tv(connected()?("● GitHub terhubung: "+prefs.getString("account","")+" · "+prefs.getString("owner","")+"/"+prefs.getString("repo","")):"● GitHub belum terhubung — buka Pengaturan untuk Login GitHub",13,connected()?teal:danger,true);
        statusChip.setPadding(dp(14),dp(10),dp(14),dp(10)); statusChip.setBackground(round(card,16,1,line));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2); cp.setMargins(0,0,0,dp(14)); statusChip.setLayoutParams(cp);
        page.addView(statusChip);

        LinearLayout c=cardBox(); page.addView(c);
        c.addView(tv("Website apa yang mau dijadikan aplikasi?",18,ink,true));
        linkIn=input("https://contoh.com",prefs.getString("last_link",""),InputType.TYPE_TEXT_VARIATION_URI);
        c.addView(linkIn);
        LinearLayout r=row();
        Button paste=smallBtn("Tempel"); paste.setOnClickListener(v->{
            ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(cm.hasPrimaryClip()&&cm.getPrimaryClip().getItemCount()>0){ linkIn.setText(cm.getPrimaryClip().getItemAt(0).coerceToText(this)); checkLink(); }
            else toast("Clipboard kosong.");
        });
        Button check=smallBtn("Cek Link"); check.setOnClickListener(v->checkLink());
        r.addView(paste); r.addView(check); c.addView(r);

        LinearLayout prev=row(); prev.setPadding(0,dp(8),0,dp(8));
        previewIcon=new ImageView(this); previewIcon.setBackground(round(Color.parseColor(themeColor),18,0,0)); previewIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        prev.addView(previewIcon,new LinearLayout.LayoutParams(dp(64),dp(64)));
        LinearLayout pt=col(); pt.setPadding(dp(14),0,0,0);
        previewName=tv("Nama aplikasi",17,ink,true); previewDomain=tv("Domain akan tampil di sini",13,muted,false);
        pt.addView(previewName); pt.addView(previewDomain); prev.addView(pt,new LinearLayout.LayoutParams(0,-2,1));
        c.addView(prev);

        c.addView(tv("Nama Aplikasi",14,ink,true));
        nameIn=input("Contoh: Stok Beras Closing",prefs.getString("last_name",""),InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameIn.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){previewName.setText(s.length()==0?"Nama aplikasi":s);}public void afterTextChanged(Editable s){}});
        c.addView(nameIn);
        c.addView(tv("Warna tema",14,ink,true));
        LinearLayout colors=row();
        String[] cols={"#0B3D36","#14532D","#1D4ED8","#7C2D12","#581C87","#111827","#B30000"};
        for(String colHex:cols){
            Button cb=new Button(this); cb.setText(colHex.equals(themeColor)?"✓":"");
            cb.setTextColor(Color.WHITE); cb.setBackground(round(Color.parseColor(colHex),999,2,line));
            cb.setOnClickListener(v->{themeColor=colHex; previewIcon.setBackground(round(Color.parseColor(colHex),18,0,0)); showTab(0);});
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(42),dp(42)); p.setMargins(dp(4),dp(6),dp(4),dp(10)); colors.addView(cb,p);
        }
        c.addView(colors);
        Button adv=btn("Pengaturan Lanjutan",false); adv.setOnClickListener(v->advancedSheet()); c.addView(adv);
        packageIn=input("Package name",prefs.getString("last_package",""),InputType.TYPE_TEXT_VARIATION_URI);
        versionIn=input("Versi",prefs.getString("last_version","1.0.0"),InputType.TYPE_TEXT_VARIATION_URI);
        iconIn=input("URL ikon (opsional)",prefs.getString("last_icon",""),InputType.TYPE_TEXT_VARIATION_URI);
        Button make=btn("Buat APK",true); make.setOnClickListener(v->startBuild()); c.addView(make);
        c.addView(tv("APK dibangun GitHub Actions di repo milikmu sendiri. Proses biasanya beberapa menit.",13,muted,false));

        LinearLayout bc=cardBox(); page.addView(bc);
        bc.addView(tv("Status Build",18,ink,true));
        buildStatus=tv(building?"Sedang membangun…":"Belum ada build berjalan.",15,ink,true); bc.addView(buildStatus);
        buildDetail=tv("",13,muted,false); bc.addView(buildDetail);
        timelineBox=col(); bc.addView(timelineBox); renderTimeline(building?2:0,building?"Berjalan":"");
        LinearLayout br=row();
        Button view=smallBtn("Lihat di GitHub"); view.setOnClickListener(v->{ if(!currentRunUrl.isEmpty()) openUrl(currentRunUrl); else toast("Belum ada build."); });
        Button cancel=smallBtn("Batalkan"); cancel.setOnClickListener(v->cancelBuild());
        br.addView(view); br.addView(cancel); bc.addView(br);
        resultBox=col(); bc.addView(resultBox);
        if(currentBuild!=null && "Selesai".equals(currentBuild.optString("status"))) renderResult(currentBuild);
    }

    void advancedSheet(){
        Dialog d=new Dialog(this); LinearLayout box=col(); box.setPadding(dp(20),dp(14),dp(20),dp(20)); box.setBackground(round(card,24,0,0));
        TextView handle=tv("━━━",14,muted,true); handle.setGravity(Gravity.CENTER); box.addView(handle);
        box.addView(tv("Pengaturan Lanjutan",19,ink,true));
        box.addView(tv("Package name dibuat otomatis dari nama bila dikosongkan. Package yang sama berarti aplikasi yang sama di HP.",13,muted,false));
        box.addView(tv("Package Name",14,ink,true)); box.addView(packageIn);
        box.addView(tv("Versi Aplikasi",14,ink,true)); box.addView(versionIn);
        box.addView(tv("URL Ikon",14,ink,true)); box.addView(iconIn);
        box.addView(tv("Kosongkan URL ikon untuk memakai ikon bawaan. Ikon PNG/JPG/WebP persegi 512×512 paling bagus.",13,muted,false));
        Button ok=btn("Simpan",true); ok.setOnClickListener(v->{saveForm(); d.dismiss();}); box.addView(ok);
        d.setContentView(box);
        Window w=d.getWindow(); if(w!=null){ w.setLayout(-1,-2); w.setGravity(Gravity.BOTTOM); w.setBackgroundDrawableResource(android.R.color.transparent); }
        d.show();
    }

    void saveForm(){
        prefs.edit().putString("last_link",linkIn.getText().toString().trim())
            .putString("last_name",nameIn.getText().toString().trim())
            .putString("last_package",packageIn.getText().toString().trim())
            .putString("last_version",versionIn.getText().toString().trim())
            .putString("last_icon",iconIn.getText().toString().trim()).apply();
    }

    void checkLink(){
        String url=normalizeUrl(linkIn.getText().toString());
        if(url==null){ alert("Link tidak valid","Tempel link website yang benar, diawali https://"); return; }
        linkIn.setText(url);
        try{
            URI u=new URI(url); String host=u.getHost();
            previewDomain.setText(host+" · "+(url.startsWith("https")?"HTTPS aman":"HTTP"));
            if(nameIn.getText().toString().trim().isEmpty()){
                String base=host.replaceFirst("^www\\.","").split("\\.")[0];
                String nice=base.substring(0,1).toUpperCase()+base.substring(1);
                nameIn.setText(nice);
            }
            exec.execute(()->{
                try{
                    HttpURLConnection c=(HttpURLConnection)new URL(u.getScheme()+"://"+host+"/favicon.ico").openConnection();
                    c.setConnectTimeout(6000); c.setReadTimeout(6000); c.setRequestProperty("User-Agent","WebToApk/1.0");
                    Bitmap bmp=BitmapFactory.decodeStream(c.getInputStream());
                    if(bmp!=null) main.post(()->previewIcon.setImageBitmap(bmp));
                }catch(Exception ignored){}
            });
        }catch(Exception e){ alert("Link tidak valid","Link tidak bisa dibaca. Periksa lagi ya."); }
    }

    String normalizeUrl(String s){
        s=s==null?"":s.trim(); if(s.isEmpty()) return null;
        if(!s.contains("://")) s="https://"+s;
        try{ URI u=new URI(s); String sch=u.getScheme();
            if(!"https".equals(sch)&&!"http".equals(sch)) return null;
            if(u.getHost()==null||!u.getHost().contains(".")) return null;
            return s;
        }catch(Exception e){ return null; }
    }
    String autoPackage(String name){
        String slug=name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+","");
        if(slug.isEmpty()||Character.isDigit(slug.charAt(0))) slug="app"+slug;
        return "id.webtoapk."+slug;
    }

    void buildHistory(LinearLayout page){
        header(page,"Riwayat","Aplikasi yang pernah kamu buat di HP ini.");
        historyBox=col(); page.addView(historyBox);
        JSONArray h=loadHistory();
        if(h.length()==0){
            LinearLayout c=cardBox(); c.addView(tv("Belum ada riwayat.",16,ink,true));
            c.addView(tv("APK yang kamu buat akan tampil di sini. Riwayat hanya tersimpan di HP ini.",14,muted,false)); historyBox.addView(c); return;
        }
        for(int i=h.length()-1;i>=0;i--){
            JSONObject o=h.optJSONObject(i); if(o==null) continue;
            LinearLayout c=cardBox();
            LinearLayout r=row();
            TextView ic=tv(o.optString("name","A").substring(0,1).toUpperCase(),20,Color.WHITE,true);
            ic.setGravity(Gravity.CENTER);
            int colr=0xFF0B3D36; try{colr=Color.parseColor(o.optString("theme","#0B3D36"));}catch(Exception ignored){}
            ic.setBackground(round(colr,16,0,0)); r.addView(ic,new LinearLayout.LayoutParams(dp(52),dp(52)));
            LinearLayout tx=col(); tx.setPadding(dp(12),0,0,0);
            tx.addView(tv(o.optString("name"),16,ink,true));
            tx.addView(tv(o.optString("url")+"\n"+o.optString("status")+" · "+o.optString("time"),13,muted,false));
            r.addView(tx,new LinearLayout.LayoutParams(0,-2,1)); c.addView(r);
            LinearLayout br=row();
            Button again=smallBtn("Build Ulang"); again.setOnClickListener(v->{
                prefs.edit().putString("last_link",o.optString("url")).putString("last_name",o.optString("name"))
                    .putString("last_package",o.optString("package")).putString("last_version",o.optString("version","1.0.0")).apply();
                themeColor=o.optString("theme","#0B3D36"); showTab(0);
            });
            Button inst=smallBtn("Instal"); inst.setOnClickListener(v->{
                File f=new File(o.optString("apk_path",""));
                if(f.exists()) installApk(f); else toast("File APK belum ada di HP ini. Build ulang dulu ya.");
            });
            Button del=smallBtn("Hapus"); del.setOnClickListener(v->{ deleteHistory(o.optString("id")); showTab(1); });
            br.addView(again); br.addView(inst); br.addView(del); c.addView(br);
            historyBox.addView(c);
        }
    }

    void buildSettings(LinearLayout page){
        header(page,"Pengaturan","Hubungkan GitHub milikmu sendiri.");
        LinearLayout c=cardBox(); page.addView(c);
        String account=prefs.getString("account","");
        connStatus=tv(connected()?("● Terhubung sebagai "+(account.isEmpty()?"akun GitHub":account)+"\nRepo: "+prefs.getString("owner","")+"/"+prefs.getString("repo","")+"\nWorkflow: build-apk.yml"):"○ Belum terhubung ke GitHub",15,connected()?teal:ink,true);
        c.addView(connStatus);
        if(!connected()){
            Button login=btn("Login GitHub",true); login.setOnClickListener(v->startOAuth()); c.addView(login);
            c.addView(tv("Login memakai OAuth Device Flow resmi GitHub. Aplikasi menampilkan kode, kamu menyetujuinya di github.com/login/device. Scope yang diminta: public_repo dan workflow, supaya aplikasi bisa menjalankan build dan mengambil hasil di repo publik milikmu. Untuk repo privat, pakai token fine-grained di bawah yang izinnya lebih sempit.",13,muted,false));
        }else{
            Button out=btn("Keluar dari GitHub",false); out.setOnClickListener(v->{
                prefs.edit().remove("token_enc").remove("account").apply(); toast("Sudah keluar. Token dihapus dari HP ini."); showTab(2);
            }); c.addView(out);
        }
        Button test=btn("Uji Koneksi GitHub API",false); test.setOnClickListener(v->testConnection()); c.addView(test);

        LinearLayout c2=cardBox(); page.addView(c2);
        c2.addView(tv("Repo Build Milikmu",18,ink,true));
        c2.addView(tv("Setiap orang memakai repo web-to-apk miliknya sendiri. Kalau belum punya, fork repo template dulu, lalu isi username dan nama repo hasil fork di sini.",14,muted,false));
        Button fork=btn("Buka Repo Template untuk Fork",false); fork.setOnClickListener(v->openUrl(TEMPLATE_REPO_URL)); c2.addView(fork);
        c2.addView(tv("Username GitHub (owner)",14,ink,true));
        ownerIn=input("Contoh: usernamekamu",prefs.getString("owner",""),InputType.TYPE_TEXT_VARIATION_URI); c2.addView(ownerIn);
        c2.addView(tv("Nama Repo",14,ink,true));
        repoIn=input("web-to-apk",prefs.getString("repo",""),InputType.TYPE_TEXT_VARIATION_URI); c2.addView(repoIn);

        LinearLayout c3=cardBox(); page.addView(c3);
        c3.addView(tv("Token Fine-Grained (Cadangan)",18,ink,true));
        c3.addView(tv("Cara ini izinnya paling sempit. Buat token di GitHub: Settings → Developer settings → Personal access tokens → Fine-grained tokens. Pilih hanya repo web-to-apk milikmu. Izin: Actions Read and write, Contents Read-only, Metadata Read-only. Tempel token hanya di aplikasi ini, jangan kirim ke siapa pun.",14,muted,false));
        tokenIn=input(loadToken().isEmpty()?"Tempel token GitHub di sini":"Token tersimpan aman di HP ini", "",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        c3.addView(tokenIn);
        Button save=btn("Simpan Pengaturan",true); save.setOnClickListener(v->{
            prefs.edit().putString("owner",ownerIn.getText().toString().trim()).putString("repo",repoIn.getText().toString().trim()).apply();
            String t=tokenIn.getText().toString().trim();
            if(!t.isEmpty()){ saveToken(t); toast("Token disimpan terenkripsi di HP ini."); }
            else toast("Pengaturan disimpan.");
            showTab(2);
        }); c3.addView(save);
        Button delTok=btn("Hapus Token dari HP Ini",false); delTok.setOnClickListener(v->{
            prefs.edit().remove("token_enc").remove("account").apply(); toast("Token dihapus."); showTab(2);
        }); c3.addView(delTok);

        LinearLayout c4=cardBox(); page.addView(c4);
        c4.addView(tv("Pengaturan Lanjutan OAuth",18,ink,true));
        c4.addView(tv("Tombol Login GitHub butuh Client ID OAuth App publik. Pemilik aplikasi membuat OAuth App sekali di GitHub, mengaktifkan Device Flow, lalu menempel Client ID di sini. Client ID bukan rahasia. Jangan pernah memasukkan Client Secret.",14,muted,false));
        clientIdIn=input("Client ID OAuth App",prefs.getString("client_id",""),InputType.TYPE_TEXT_VARIATION_URI); c4.addView(clientIdIn);
        Button saveCid=btn("Simpan Client ID",false); saveCid.setOnClickListener(v->{
            prefs.edit().putString("client_id",clientIdIn.getText().toString().trim()).apply(); toast("Client ID disimpan di HP ini.");
        }); c4.addView(saveCid);
        Button clearHist=btn("Hapus Semua Riwayat",false); clearHist.setOnClickListener(v->{
            prefs.edit().remove("history").apply(); toast("Riwayat dihapus dari HP ini.");
        }); c4.addView(clearHist);
        c4.addView(tv("Web to APK versi 1.0.0. Token dan riwayat hanya ada di HP ini, tidak dibagikan ke teman yang menerima APK.",13,muted,false));
    }

    void openUrl(String url){ try{ startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }catch(Exception e){ toast("Tidak bisa membuka link."); } }

    // ---------- GitHub API ----------
    static class ApiResult{ int code; String body; ApiResult(int c,String b){code=c;body=b;} }
    ApiResult api(String method,String path,String token,String json) throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL("https://api.github.com"+path).openConnection();
        c.setRequestMethod(method); c.setConnectTimeout(15000); c.setReadTimeout(30000);
        c.setRequestProperty("Accept","application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
        c.setRequestProperty("User-Agent","WebToApk-Builder/1.0");
        if(token!=null&&!token.isEmpty()) c.setRequestProperty("Authorization","Bearer "+token);
        if(json!=null){ c.setDoOutput(true); c.setRequestProperty("Content-Type","application/json");
            try(OutputStream os=c.getOutputStream()){ os.write(json.getBytes(StandardCharsets.UTF_8)); } }
        int code=c.getResponseCode();
        InputStream is=code>=400?c.getErrorStream():c.getInputStream();
        String body=is==null?"":new String(readAll(is),StandardCharsets.UTF_8);
        return new ApiResult(code,body);
    }
    byte[] readAll(InputStream is) throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream(); byte[] buf=new byte[8192]; int n;
        while((n=is.read(buf))>0) out.write(buf,0,n); return out.toByteArray();
    }
    String apiError(ApiResult r){
        if(r.code==401) return "Token GitHub salah atau sudah kedaluwarsa. Login lagi atau buat token baru.";
        if(r.code==403 && r.body.contains("rate limit")) return "GitHub sedang membatasi permintaan (rate limit). Tunggu beberapa menit lalu coba lagi.";
        if(r.code==403) return "Izin GitHub kurang. Pastikan token punya izin Actions Read and write untuk repo ini.";
        if(r.code==404) return "Repo atau workflow tidak ditemukan. Periksa username, nama repo, dan pastikan repo hasil fork berisi workflow build-apk.yml.";
        if(r.code==422) return "GitHub menolak data build. Periksa link, nama, dan package name.";
        return "GitHub menjawab error "+r.code+". Coba lagi sebentar.";
    }
    String ownerRepoPath(){ return "/repos/"+Uri.encode(prefs.getString("owner","").trim())+"/"+Uri.encode(prefs.getString("repo","").trim()); }

    void testConnection(){
        String token=loadToken();
        if(ownerIn!=null) prefs.edit().putString("owner",ownerIn.getText().toString().trim()).putString("repo",repoIn.getText().toString().trim()).apply();
        if(token.isEmpty()){ alert("Belum login","Tekan Login GitHub, atau tempel token fine-grained lalu Simpan Pengaturan."); return; }
        if(prefs.getString("owner","").isEmpty()||prefs.getString("repo","").isEmpty()){ alert("Repo belum diisi","Isi username GitHub dan nama repo web-to-apk milikmu dulu."); return; }
        toast("Menguji koneksi GitHub…");
        exec.execute(()->{
            try{
                ApiResult me=api("GET","/user",token,null);
                if(me.code!=200){ String e=apiError(me); main.post(()->alert("Koneksi gagal",e)); return; }
                String login=new JSONObject(me.body).optString("login");
                ApiResult repo=api("GET",ownerRepoPath(),token,null);
                if(repo.code!=200){ String e=apiError(repo); main.post(()->alert("Repo bermasalah",e)); return; }
                ApiResult wf=api("GET",ownerRepoPath()+"/actions/workflows/build-apk.yml",token,null);
                prefs.edit().putString("account",login).apply();
                main.post(()->{
                    alert("GitHub terhubung","Akun: "+login+"\nRepo: "+prefs.getString("owner","")+"/"+prefs.getString("repo","")+"\nWorkflow build-apk.yml: "+(wf.code==200?"ditemukan, siap build.":"BELUM ditemukan. Pastikan repo hasil fork lengkap."));
                    showTab(2);
                });
            }catch(Exception e){ main.post(()->alert("Koneksi gagal","Internet terputus atau GitHub tidak menjawab. Periksa koneksi lalu coba lagi.")); }
        });
    }

    // ---------- OAuth Device Flow ----------
    void startOAuth(){
        String cid=prefs.getString("client_id","").trim();
        if(cid.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Login GitHub perlu Client ID")
                .setMessage("Pemilik aplikasi perlu membuat OAuth App sekali di GitHub:\n\n1. GitHub → Settings → Developer settings → OAuth Apps → New OAuth App.\n2. Isi nama Web to APK dan homepage repo template.\n3. Centang Enable Device Flow.\n4. Salin Client ID (bukan Client Secret).\n5. Tempel Client ID di Pengaturan Lanjutan OAuth di aplikasi ini.\n\nSesudah itu tombol Login GitHub langsung bekerja untukmu dan teman-teman. Sementara ini, jalur token fine-grained di bawah tetap bisa dipakai.")
                .setPositiveButton("Mengerti",null)
                .setNeutralButton("Buka GitHub", (d,w)->openUrl("https://github.com/settings/developers"))
                .show();
            return;
        }
        toast("Meminta kode login ke GitHub…");
        exec.execute(()->{
            try{
                String form="client_id="+URLEncoder.encode(cid,"UTF-8")+"&scope="+URLEncoder.encode("public_repo workflow","UTF-8");
                HttpURLConnection c=(HttpURLConnection)new URL("https://github.com/login/device/code").openConnection();
                c.setRequestMethod("POST"); c.setDoOutput(true); c.setConnectTimeout(15000); c.setReadTimeout(15000);
                c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
                try(OutputStream os=c.getOutputStream()){ os.write(form.getBytes(StandardCharsets.UTF_8)); }
                String body=new String(readAll(c.getInputStream()),StandardCharsets.UTF_8);
                JSONObject o=new JSONObject(body);
                String deviceCode=o.getString("device_code"), userCode=o.getString("user_code");
                int interval=Math.max(5,o.optInt("interval",5));
                main.post(()->showDeviceCode(userCode));
                pollOAuth(cid,deviceCode,interval,System.currentTimeMillis()+o.optInt("expires_in",900)*1000L);
            }catch(Exception e){ main.post(()->alert("Login gagal","Tidak bisa meminta kode ke GitHub. Periksa internet dan Client ID.")); }
        });
    }
    void showDeviceCode(String code){
        LinearLayout box=col(); box.setPadding(dp(22),dp(18),dp(22),dp(10));
        box.addView(tv("Masukkan kode ini di GitHub:",15,ink,false));
        TextView big=tv(code,34,teal,true); big.setGravity(Gravity.CENTER); big.setPadding(0,dp(14),0,dp(14)); box.addView(big);
        box.addView(tv("Tekan Buka GitHub, tempel kode, lalu setujui. Aplikasi ini menunggu otomatis.",14,muted,false));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Login GitHub").setView(box)
            .setPositiveButton("Buka github.com/login/device",(x,w)->openUrl("https://github.com/login/device"))
            .setNeutralButton("Salin Kode",(x,w)->{
                ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("kode",code)); toast("Kode disalin.");
            }).setNegativeButton("Tutup",null).create();
        d.show();
    }
    void pollOAuth(String cid,String deviceCode,int interval,long deadline){
        int wait=interval;
        while(System.currentTimeMillis()<deadline){
            try{ Thread.sleep(wait*1000L); }catch(Exception ignored){}
            try{
                String form="client_id="+URLEncoder.encode(cid,"UTF-8")+"&device_code="+URLEncoder.encode(deviceCode,"UTF-8")+"&grant_type=urn:ietf:params:oauth:grant-type:device_code";
                HttpURLConnection c=(HttpURLConnection)new URL("https://github.com/login/oauth/access_token").openConnection();
                c.setRequestMethod("POST"); c.setDoOutput(true); c.setConnectTimeout(15000); c.setReadTimeout(15000);
                c.setRequestProperty("Accept","application/json"); c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
                try(OutputStream os=c.getOutputStream()){ os.write(form.getBytes(StandardCharsets.UTF_8)); }
                JSONObject o=new JSONObject(new String(readAll(c.getInputStream()),StandardCharsets.UTF_8));
                if(o.has("access_token")){
                    String token=o.getString("access_token"); saveToken(token);
                    String login="";
                    try{ ApiResult me=api("GET","/user",token,null); if(me.code==200) login=new JSONObject(me.body).optString("login"); }catch(Exception ignored){}
                    final String lg=login;
                    prefs.edit().putString("account",lg).apply();
                    main.post(()->{ alert("Login berhasil","Terhubung sebagai "+lg+". Sekarang isi username dan nama repo web-to-apk milikmu, lalu Uji Koneksi."); showTab(2); });
                    return;
                }
                String err=o.optString("error");
                if("authorization_pending".equals(err)) continue;
                if("slow_down".equals(err)){ wait+=5; continue; }
                if("expired_token".equals(err)){ main.post(()->alert("Kode kedaluwarsa","Kode login sudah lewat waktu. Tekan Login GitHub lagi untuk kode baru.")); return; }
                if("access_denied".equals(err)){ main.post(()->alert("Login dibatalkan","Kamu menolak izin di GitHub. Tidak apa-apa, tidak ada yang terhubung.")); return; }
                main.post(()->alert("Login gagal","GitHub menjawab: "+err)); return;
            }catch(Exception e){ /* internet sesaat, coba lagi */ }
        }
        main.post(()->alert("Kode kedaluwarsa","Waktu login habis. Tekan Login GitHub lagi."));
    }

    // ---------- Build ----------
    void renderTimeline(int step,String state){
        if(timelineBox==null) return; timelineBox.removeAllViews();
        String[] steps={"Mengirim ke GitHub","Menunggu antrean","Menyiapkan Android","Membangun APK","Mengunggah hasil","Selesai"};
        for(int i=0;i<steps.length;i++){
            String mark=i<step?"✓":(i==step&&"Berjalan".equals(state)?"◌":"○");
            int col=i<step?teal:(i==step&&"Gagal".equals(state)?danger:muted);
            TextView t=tv(mark+"  "+steps[i],14,col,i==step); t.setPadding(0,dp(3),0,dp(3)); timelineBox.addView(t);
        }
    }
    void setBuildUi(String status,String detail,int step,String state){
        main.post(()->{ if(buildStatus!=null){buildStatus.setText(status); buildDetail.setText(detail); renderTimeline(step,state);} });
    }

    void startBuild(){
        if(building){ toast("Build sedang berjalan. Tunggu selesai dulu ya."); return; }
        String url=normalizeUrl(linkIn.getText().toString());
        String name=nameIn.getText().toString().trim();
        if(url==null){ alert("Link tidak valid","Tempel link website yang benar, diawali https://"); return; }
        if(name.isEmpty()){ alert("Nama kosong","Isi nama aplikasi dulu."); return; }
        if(!connected()){ alert("GitHub belum terhubung","Buka Pengaturan: Login GitHub atau isi token, username, dan repo web-to-apk milikmu."); showTab(2); return; }
        String pkg=packageIn.getText().toString().trim(); if(pkg.isEmpty()) pkg=autoPackage(name);
        if(!pkg.matches("[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+")){ alert("Package name tidak valid","Contoh yang benar: id.djadimulyo.stok"); return; }
        String version=versionIn.getText().toString().trim(); if(version.isEmpty()) version="1.0.0";
        String icon=iconIn.getText().toString().trim();
        saveForm();
        String clientId="wta-"+Long.toString(System.currentTimeMillis(),36)+"-"+Integer.toString(new Random().nextInt(99999),36);
        JSONObject rec=new JSONObject();
        try{ rec.put("id",clientId); rec.put("name",name); rec.put("url",url); rec.put("package",pkg);
            rec.put("version",version); rec.put("theme",themeColor); rec.put("status","Berjalan");
            rec.put("time",new SimpleDateFormat("dd MMM yyyy HH:mm",new Locale("id")).format(new Date()));
        }catch(Exception ignored){}
        currentBuild=rec; upsertHistory(rec);
        building=true; currentRunId=-1; currentRunUrl="";
        setBuildUi("Mengirim ke GitHub…",name+" · "+url,0,"Berjalan");
        String token=loadToken();
        exec.execute(()->{
            try{
                JSONObject inputs=new JSONObject();
                inputs.put("website_url",url); inputs.put("app_name",name); inputs.put("package_name",pkg);
                inputs.put("version_name",version); inputs.put("icon_url",icon); inputs.put("theme_color",themeColor);
                inputs.put("client_request_id",clientId);
                JSONObject payload=new JSONObject(); payload.put("ref","main"); payload.put("inputs",inputs);
                ApiResult r=api("POST",ownerRepoPath()+"/actions/workflows/build-apk.yml/dispatches",token,payload.toString());
                if(r.code!=204) throw new Exception(apiError(r));
                setBuildUi("Menunggu antrean GitHub…","Build "+name+" sudah terkirim.",1,"Berjalan");
                long runId=-1; String runUrl="";
                for(int i=0;i<40&&runId<0;i++){
                    Thread.sleep(4000);
                    ApiResult runs=api("GET",ownerRepoPath()+"/actions/workflows/build-apk.yml/runs?event=workflow_dispatch&per_page=20",token,null);
                    if(runs.code==200){
                        JSONArray arr=new JSONObject(runs.body).optJSONArray("workflow_runs");
                        if(arr!=null) for(int j=0;j<arr.length();j++){
                            JSONObject run=arr.getJSONObject(j);
                            if(run.optString("name").contains(clientId)||run.optString("display_title").contains(clientId)){
                                runId=run.optLong("id"); runUrl=run.optString("html_url"); break;
                            }
                        }
                    }
                }
                if(runId<0) throw new Exception("Build terkirim tetapi run belum ditemukan. Buka Riwayat/GitHub untuk memeriksa.");
                currentRunId=runId; currentRunUrl=runUrl;
                rec.put("run_url",runUrl); upsertHistory(rec);
                String conclusion="";
                for(int i=0;i<180;i++){
                    ApiResult run=api("GET",ownerRepoPath()+"/actions/runs/"+runId,token,null);
                    if(run.code!=200) throw new Exception(apiError(run));
                    JSONObject o=new JSONObject(run.body);
                    String status=o.optString("status"); conclusion=o.optString("conclusion");
                    if("completed".equals(status)) break;
                    if("queued".equals(status)||"waiting".equals(status)||"pending".equals(status))
                        setBuildUi("Menunggu antrean GitHub…","Biasanya mulai dalam 1 menit.",1,"Berjalan");
                    else setBuildUi("Membangun APK di GitHub…","Menyiapkan Android dan mengompilasi "+name+".",3,"Berjalan");
                    Thread.sleep(8000);
                }
                if(!"success".equals(conclusion)) throw new Exception("Build gagal di GitHub ("+conclusion+"). Ketuk Lihat di GitHub untuk detail, lalu coba lagi.");
                setBuildUi("Mengunduh hasil APK…","Build selesai, mengambil artifact.",4,"Berjalan");
                ApiResult arts=api("GET",ownerRepoPath()+"/actions/runs/"+runId+"/artifacts",token,null);
                if(arts.code!=200) throw new Exception(apiError(arts));
                JSONArray arr=new JSONObject(arts.body).optJSONArray("artifacts");
                JSONObject art=null;
                if(arr!=null) for(int j=0;j<arr.length();j++){ JSONObject a=arr.getJSONObject(j); if(!a.optBoolean("expired")){art=a;break;} }
                if(art==null) throw new Exception("Artifact APK tidak ditemukan atau sudah kedaluwarsa. Build ulang ya.");
                File apk=downloadArtifact(art.optLong("id"),token,name);
                rec.put("status","Selesai"); rec.put("apk_path",apk.getAbsolutePath()); rec.put("size",apk.length());
                upsertHistory(rec); currentBuild=rec; building=false;
                setBuildUi("APK siap diinstal",name+" versi "+version+" · "+Math.max(1,apk.length()/1024)+" KB",6,"Selesai");
                main.post(()->{ if(resultBox!=null) renderResult(rec); notifyDone(name,true); });
            }catch(Exception e){
                building=false;
                try{ rec.put("status","Gagal"); upsertHistory(rec); }catch(Exception ignored){}
                String msg=e.getMessage()==null?"Terjadi kesalahan.":e.getMessage();
                setBuildUi("Build gagal",msg,3,"Gagal");
                main.post(()->notifyDone(name,false));
            }
        });
    }

    File downloadArtifact(long artifactId,String token,String appName) throws Exception{
        String url="https://api.github.com"+ownerRepoPath()+"/actions/artifacts/"+artifactId+"/zip";
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setInstanceFollowRedirects(false); c.setConnectTimeout(15000); c.setReadTimeout(60000);
        c.setRequestProperty("Authorization","Bearer "+token);
        c.setRequestProperty("Accept","application/vnd.github+json"); c.setRequestProperty("User-Agent","WebToApk-Builder/1.0");
        int code=c.getResponseCode();
        InputStream is;
        if(code>=300&&code<400){
            String loc=c.getHeaderField("Location");
            HttpURLConnection c2=(HttpURLConnection)new URL(loc).openConnection();
            c2.setConnectTimeout(15000); c2.setReadTimeout(60000);
            is=c2.getInputStream();
        }else if(code==200){ is=c.getInputStream(); }
        else throw new Exception(apiError(new ApiResult(code,"")));
        File dir=new File(getFilesDir(),"apks"); dir.mkdirs();
        String safe=appName.replaceAll("[^A-Za-z0-9 _-]","").trim().replace(' ','-');
        if(safe.isEmpty()) safe="aplikasi";
        File apk=new File(dir,safe+".apk");
        boolean found=false;
        try(ZipInputStream zis=new ZipInputStream(is)){
            ZipEntry e;
            while((e=zis.getNextEntry())!=null){
                if(e.getName().toLowerCase(Locale.ROOT).endsWith(".apk")){
                    try(FileOutputStream fos=new FileOutputStream(apk)){ byte[] buf=new byte[16384]; int n; while((n=zis.read(buf))>0) fos.write(buf,0,n); }
                    found=true; break;
                }
            }
        }
        if(!found||apk.length()==0) throw new Exception("Artifact tidak berisi file APK.");
        return apk;
    }

    void cancelBuild(){
        if(currentRunId<0){ toast("Belum ada build berjalan."); return; }
        String token=loadToken(); long id=currentRunId;
        exec.execute(()->{
            try{ ApiResult r=api("POST",ownerRepoPath()+"/actions/runs/"+id+"/cancel",token,"{}");
                main.post(()->toast(r.code==202?"Permintaan batal terkirim.":"Tidak bisa membatalkan build ini."));
            }catch(Exception e){ main.post(()->toast("Internet terputus, batal belum terkirim.")); }
        });
    }

    void renderResult(JSONObject rec){
        resultBox.removeAllViews();
        File apk=new File(rec.optString("apk_path",""));
        resultBox.addView(tv("APK Siap",17,teal,true));
        resultBox.addView(tv(rec.optString("name")+" versi "+rec.optString("version")+"\n"+rec.optString("package")+" · "+Math.max(1,apk.length()/1024)+" KB",14,muted,false));
        Button inst=btn("Instal APK",true); inst.setOnClickListener(v->installApk(apk)); resultBox.addView(inst);
        LinearLayout r=row();
        Button share=smallBtn("Bagikan"); share.setOnClickListener(v->shareApk(apk));
        Button save=smallBtn("Simpan ke Unduhan"); save.setOnClickListener(v->saveToDownloads(apk));
        r.addView(share); r.addView(save); resultBox.addView(r);
    }

    void installApk(File apk){
        if(!apk.exists()){ toast("File APK tidak ditemukan."); return; }
        if(Build.VERSION.SDK_INT>=26 && !getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(this).setTitle("Izinkan instal aplikasi")
                .setMessage("Android perlu izin agar Web to APK bisa menginstal APK hasil build. Aktifkan \"Izinkan dari sumber ini\", lalu kembali dan ketuk Instal lagi.")
                .setPositiveButton("Buka Pengaturan",(d,w)->{
                    try{ startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName()))); }catch(Exception ignored){}
                }).setNegativeButton("Nanti",null).show();
            return;
        }
        Uri uri=FileProvider.getUriForFile(this,"id.webtoapk.builder.files",apk);
        Intent i=new Intent(Intent.ACTION_VIEW); i.setDataAndType(uri,"application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_ACTIVITY_NEW_TASK);
        try{ startActivity(i); }catch(Exception e){ toast("Installer Android tidak bisa dibuka."); }
    }
    void shareApk(File apk){
        if(!apk.exists()){ toast("File APK tidak ditemukan."); return; }
        Uri uri=FileProvider.getUriForFile(this,"id.webtoapk.builder.files",apk);
        Intent i=new Intent(Intent.ACTION_SEND); i.setType("application/vnd.android.package-archive");
        i.putExtra(Intent.EXTRA_STREAM,uri); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i,"Bagikan APK"));
    }
    void saveToDownloads(File apk){
        exec.execute(()->{
            try{
                if(Build.VERSION.SDK_INT>=29){
                    ContentValues cv=new ContentValues();
                    cv.put(MediaStore.Downloads.DISPLAY_NAME,apk.getName());
                    cv.put(MediaStore.Downloads.MIME_TYPE,"application/vnd.android.package-archive");
                    Uri uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv);
                    try(InputStream is=new FileInputStream(apk); OutputStream os=getContentResolver().openOutputStream(uri)){
                        byte[] buf=new byte[16384]; int n; while((n=is.read(buf))>0) os.write(buf,0,n);
                    }
                }else{
                    File out=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),apk.getName());
                    try(InputStream is=new FileInputStream(apk); FileOutputStream os=new FileOutputStream(out)){
                        byte[] buf=new byte[16384]; int n; while((n=is.read(buf))>0) os.write(buf,0,n);
                    }
                }
                main.post(()->toast("APK tersimpan di folder Unduhan."));
            }catch(Exception e){ main.post(()->toast("Gagal menyimpan ke Unduhan.")); }
        });
    }
    void notifyDone(String name,boolean ok){
        try{
            NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            if(Build.VERSION.SDK_INT>=26) nm.createNotificationChannel(new NotificationChannel("build","Status Build",NotificationManager.IMPORTANCE_DEFAULT));
            Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"build"):new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
             .setContentTitle(ok?"APK siap diinstal":"Build APK gagal")
             .setContentText(name).setAutoCancel(true);
            nm.notify((int)(System.currentTimeMillis()%100000),b.build());
        }catch(Exception ignored){}
    }

    // ---------- History & token crypto ----------
    JSONArray loadHistory(){
        try{ return new JSONArray(prefs.getString("history","[]")); }catch(Exception e){ return new JSONArray(); }
    }
    synchronized void upsertHistory(JSONObject rec){
        JSONArray h=loadHistory(); JSONArray out=new JSONArray(); boolean replaced=false;
        for(int i=0;i<h.length();i++){ JSONObject o=h.optJSONObject(i);
            if(o!=null&&o.optString("id").equals(rec.optString("id"))){ out.put(rec); replaced=true; }
            else if(o!=null) out.put(o); }
        if(!replaced) out.put(rec);
        while(out.length()>50) out.remove(0);
        prefs.edit().putString("history",out.toString()).apply();
    }
    void deleteHistory(String id){
        JSONArray h=loadHistory(); JSONArray out=new JSONArray();
        for(int i=0;i<h.length();i++){ JSONObject o=h.optJSONObject(i); if(o!=null&&!o.optString("id").equals(id)) out.put(o); }
        prefs.edit().putString("history",out.toString()).apply();
    }
    SecretKey tokenKey() throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
        if(ks.containsAlias("webtoapk_token")) return ((KeyStore.SecretKeyEntry)ks.getEntry("webtoapk_token",null)).getSecretKey();
        KeyGenerator kg=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder("webtoapk_token",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return kg.generateKey();
    }
    void saveToken(String token){
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,tokenKey());
            byte[] enc=c.doFinal(token.getBytes(StandardCharsets.UTF_8));
            String stored=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(enc,Base64.NO_WRAP);
            prefs.edit().putString("token_enc",stored).apply();
        }catch(Exception e){ toast("Token gagal disimpan aman."); }
    }
    String loadToken(){
        String stored=prefs.getString("token_enc","");
        if(stored.isEmpty()) return "";
        try{
            String[] parts=stored.split(":");
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,tokenKey(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
            return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
        }catch(Exception e){ return ""; }
    }
}
