package id.webtoapk.template;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.util.Locale;

public class MainActivity extends Activity {
    WebView web; ProgressBar progress; LinearLayout errorBox, splash;
    ValueCallback<Uri[]> fileCallback;
    static final int FILE_REQ = 42;

    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        int theme=Color.parseColor(BuildConfig.THEME_COLOR);
        getWindow().setStatusBarColor(theme); getWindow().setNavigationBarColor(theme);
        FrameLayout root=new FrameLayout(this);
        web=new WebView(this);
        WebSettings s=web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true); s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true); s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString()+" WebToApk/1.0");
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,true);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest req){
                String url=req.getUrl().toString(); String scheme=req.getUrl().getScheme();
                if("http".equals(scheme)||"https".equals(scheme)) return false;
                try{
                    Intent i;
                    if(url.startsWith("intent://")) i=Intent.parseUri(url,Intent.URI_INTENT_SCHEME);
                    else i=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i);
                }catch(Exception e){ Toast.makeText(MainActivity.this,"Aplikasi tujuan tidak ditemukan.",Toast.LENGTH_LONG).show(); }
                return true;
            }
            @Override public void onPageStarted(WebView v,String url,android.graphics.Bitmap fav){
                progress.setVisibility(View.VISIBLE); errorBox.setVisibility(View.GONE);
            }
            @Override public void onPageFinished(WebView v,String url){
                progress.setVisibility(View.GONE); splash.setVisibility(View.GONE);
            }
            @Override public void onReceivedError(WebView v,WebResourceRequest req,WebResourceError err){
                if(req.isForMainFrame()){ progress.setVisibility(View.GONE); splash.setVisibility(View.GONE); errorBox.setVisibility(View.VISIBLE); }
            }
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public void onProgressChanged(WebView v,int p){
                progress.setProgress(p); progress.setVisibility(p>=100?View.GONE:View.VISIBLE);
            }
            @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> cb,FileChooserParams params){
                if(fileCallback!=null) fileCallback.onReceiveValue(null);
                fileCallback=cb;
                try{ startActivityForResult(params.createIntent(),FILE_REQ); return true; }
                catch(Exception e){ fileCallback=null; return false; }
            }
        });
        web.setDownloadListener((url,ua,disposition,mime,len)->{
            try{
                DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url));
                r.setMimeType(mime); r.addRequestHeader("User-Agent",ua);
                String name=URLUtil.guessFileName(url,disposition,mime);
                r.setTitle(name); r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,name);
                ((DownloadManager)getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
                Toast.makeText(this,"Unduhan dimulai.",Toast.LENGTH_SHORT).show();
            }catch(Exception e){
                try{ startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url))); }catch(Exception ignored){}
            }
        });
        root.addView(web,new FrameLayout.LayoutParams(-1,-1));
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100); progress.getProgressDrawable().setColorFilter(0xFFB7E26B,android.graphics.PorterDuff.Mode.SRC_IN);
        root.addView(progress,new FrameLayout.LayoutParams(-1,dp(4),Gravity.TOP));

        splash=new LinearLayout(this); splash.setOrientation(LinearLayout.VERTICAL); splash.setGravity(Gravity.CENTER);
        splash.setBackgroundColor(theme);
        TextView st=new TextView(this); st.setText(BuildConfig.APP_NAME); st.setTextColor(Color.WHITE);
        st.setTextSize(28); st.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); st.setGravity(Gravity.CENTER);
        splash.addView(st);
        ProgressBar sp=new ProgressBar(this); splash.addView(sp);
        root.addView(splash,new FrameLayout.LayoutParams(-1,-1));

        errorBox=new LinearLayout(this); errorBox.setOrientation(LinearLayout.VERTICAL); errorBox.setGravity(Gravity.CENTER);
        errorBox.setPadding(dp(28),dp(28),dp(28),dp(28)); errorBox.setBackgroundColor(0xFFF3EFE2); errorBox.setVisibility(View.GONE);
        TextView et=new TextView(this); et.setText("Tidak bisa membuka halaman"); et.setTextSize(22);
        et.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); et.setTextColor(0xFF14231E); et.setGravity(Gravity.CENTER); errorBox.addView(et);
        TextView em=new TextView(this); em.setText("Periksa koneksi internetmu, lalu coba lagi."); em.setTextSize(15);
        em.setTextColor(0xFF5D6E64); em.setGravity(Gravity.CENTER); em.setPadding(0,dp(10),0,dp(18)); errorBox.addView(em);
        Button retry=new Button(this); retry.setText("Coba Lagi"); retry.setAllCaps(false);
        retry.setOnClickListener(v->{ errorBox.setVisibility(View.GONE); web.reload(); });
        errorBox.addView(retry,new LinearLayout.LayoutParams(-1,dp(52)));
        root.addView(errorBox,new FrameLayout.LayoutParams(-1,-1));

        setContentView(root);
        if(b!=null) web.restoreState(b); else web.loadUrl(BuildConfig.WEBSITE_URL);
        new Handler(Looper.getMainLooper()).postDelayed(()->splash.setVisibility(View.GONE),3500);
    }
    int dp(int v){ return Math.round(v*getResources().getDisplayMetrics().density); }
    @Override protected void onSaveInstanceState(Bundle out){ super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onActivityResult(int req,int res,Intent data){
        super.onActivityResult(req,res,data);
        if(req==FILE_REQ&&fileCallback!=null){
            Uri[] result=null;
            if(res==RESULT_OK&&data!=null){
                if(data.getClipData()!=null){ result=new Uri[data.getClipData().getItemCount()];
                    for(int i=0;i<result.length;i++) result[i]=data.getClipData().getItemAt(i).getUri(); }
                else if(data.getData()!=null) result=new Uri[]{data.getData()};
            }
            fileCallback.onReceiveValue(result); fileCallback=null;
        }
    }
    @Override public void onBackPressed(){
        if(errorBox.getVisibility()==View.VISIBLE){ errorBox.setVisibility(View.GONE); web.reload(); }
        else if(web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
