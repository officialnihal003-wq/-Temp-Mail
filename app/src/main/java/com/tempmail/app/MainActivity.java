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
  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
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
    @JavascriptInterface public void request(String path, String method, String body, String id) {
      executor.execute(() -> {
        int code = 0; String response;
        try {
          URL url = new URL("https://api.mail.tm" + path);
          HttpURLConnection c = (HttpURLConnection) url.openConnection();
          c.setRequestMethod(method); c.setConnectTimeout(15000); c.setReadTimeout(20000);
          c.setRequestProperty("Accept", "application/json");
          if (body != null && !body.isEmpty()) {
            c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json");
            try(OutputStream o=c.getOutputStream()){o.write(body.getBytes(StandardCharsets.UTF_8));}
          }
          code=c.getResponseCode();
          InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          if(in!=null){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
          response=out.toString("UTF-8"); c.disconnect();
        } catch(Exception e) { response="{\"error\":"+org.json.JSONObject.quote(e.getMessage()==null?"Network error":e.getMessage())+"}"; }
        final int status=code; final String result=response;
        runOnUiThread(() -> {
          String js="window.__nativeResponse("+org.json.JSONObject.quote(id)+","+status+","+org.json.JSONObject.quote(result)+")";
          web.evaluateJavascript(js,null);
        });
      });
    }
  }
  @Override protected void onDestroy(){executor.shutdownNow();super.onDestroy();}
}
