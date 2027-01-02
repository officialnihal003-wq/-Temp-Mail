package com.tempmail.app;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

public class MainActivity extends Activity {
  private WebView web;
  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    CookieHandler.setDefault(cookieManager);
    web = new WebView(this);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    web.addJavascriptInterface(new ApiBridge(), "NativeApi");
    web.setWebViewClient(new android.webkit.WebViewClient());
    setContentView(web);
    web.loadUrl("file:///android_asset/index.html");
  }
  private class ApiBridge {
    @JavascriptInterface public void request(String query, String id) {
      executor.execute(() -> {
        if (query.startsWith("f=get_email_address")) {
          cookieManager.getCookieStore().removeAll();
        }
        int code = 0; String response;
        try {
          URL url = new URL("https://api.guerrillamail.com/ajax.php?" + query);
          HttpURLConnection c = (HttpURLConnection) url.openConnection();
          c.setRequestMethod("GET"); c.setConnectTimeout(20000); c.setReadTimeout(25000);
          c.setRequestProperty("Accept", "application/json");
          c.setRequestProperty("User-Agent", "TempMailAndroid/1.0");
          code=c.getResponseCode();
          InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          if(in!=null){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
          response=out.toString("UTF-8"); c.disconnect();
        } catch(Exception e) { response="{\"error\":"+org.json.JSONObject.quote(e.getMessage()==null?"Network error":e.getMessage())+"}"; }
        final int status=code; final String result=response;
        runOnUiThread(() -> web.evaluateJavascript("window.__nativeResponse("+org.json.JSONObject.quote(id)+","+status+","+org.json.JSONObject.quote(result)+")",null));
      });
    }
  }
  @Override protected void onDestroy(){executor.shutdownNow();super.onDestroy();}
}
