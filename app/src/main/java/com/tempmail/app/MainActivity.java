package com.tempmail.app;

import android.app.Activity;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.content.Intent;
import android.net.Uri;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.util.Log;

import androidx.core.content.ContextCompat;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
  private WebView web;
  private CredentialManager credentialManager;
  private FirebaseAuth firebaseAuth;
  private final ExecutorService executor = Executors.newSingleThreadExecutor();
  private final CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    credentialManager = CredentialManager.create(getBaseContext());
    firebaseAuth = FirebaseAuth.getInstance();
    CookieHandler.setDefault(cookieManager);
    web = new WebView(this);
    WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true);
    s.setDomStorageEnabled(true);
    web.addJavascriptInterface(new ApiBridge(), "NativeApi");
    web.setWebViewClient(new WebViewClient() {
      @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        Uri uri = request.getUrl();
        if ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme())) {
          try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
          catch (Exception ignored) { }
          return true;
        }
        return false;
      }
    });
    setContentView(web);
    web.loadUrl("file:///android_asset/index.html");
  }

  private void startGoogleSignIn() {
    try {
      GetGoogleIdOption googleIdOption = new GetGoogleIdOption.Builder()
          .setFilterByAuthorizedAccounts(false)
          .setServerClientId(getString(R.string.default_web_client_id))
          .build();
      GetCredentialRequest request = new GetCredentialRequest.Builder()
          .addCredentialOption(googleIdOption)
          .build();

      credentialManager.getCredentialAsync(
          this,
          request,
          new CancellationSignal(),
          ContextCompat.getMainExecutor(this),
          new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
            @Override public void onResult(GetCredentialResponse result) {
              handleGoogleCredential(result.getCredential());
            }
            @Override public void onError(GetCredentialException e) {
              sendAuthResult(false, null, null, e.getMessage());
            }
          }
      );
    } catch (Exception e) {
      sendAuthResult(false, null, null, e.getMessage());
    }
  }

  private void handleGoogleCredential(Credential credential) {
    if (!(credential instanceof CustomCredential)
        || !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
      sendAuthResult(false, null, null, "Google account credential was not returned.");
      return;
    }
    try {
      GoogleIdTokenCredential googleCredential =
          GoogleIdTokenCredential.createFrom(((CustomCredential) credential).getData());
      AuthCredential firebaseCredential =
          GoogleAuthProvider.getCredential(googleCredential.getIdToken(), null);
      firebaseAuth.signInWithCredential(firebaseCredential)
          .addOnCompleteListener(this, task -> {
            if (task.isSuccessful()) {
              FirebaseUser user = firebaseAuth.getCurrentUser();
              sendAuthResult(true,
                  user == null ? null : user.getEmail(),
                  user == null ? null : user.getDisplayName(), null);
            } else {
              sendAuthResult(false, null, null,
                  task.getException() == null ? "Firebase sign-in failed." : task.getException().getMessage());
            }
          });
    } catch (Exception e) {
      sendAuthResult(false, null, null, e.getMessage());
    }
  }

  private void sendAuthResult(boolean success, String email, String name, String error) {
    if (web == null) return;
    org.json.JSONObject data = new org.json.JSONObject();
    try {
      data.put("success", success);
      data.put("email", email == null ? org.json.JSONObject.NULL : email);
      data.put("name", name == null ? org.json.JSONObject.NULL : name);
      data.put("error", error == null ? org.json.JSONObject.NULL : error);
    } catch (org.json.JSONException ignored) { }
    final String json = data.toString();
    runOnUiThread(() -> {
      if (web != null) web.evaluateJavascript("window.__googleAuthResult && window.__googleAuthResult(" +
          org.json.JSONObject.quote(json) + ")", null);
    });
  }

  private void createEmailAccount(String email, String password) {
    firebaseAuth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(this, task -> {
      if (task.isSuccessful()) sendAuthResult(true, firebaseAuth.getCurrentUser().getEmail(), null, null);
      else sendAuthResult(false, null, null, task.getException() == null ? "Account creation failed." : task.getException().getMessage());
    });
  }

  private void loginEmailAccount(String email, String password) {
    firebaseAuth.signInWithEmailAndPassword(email, password).addOnCompleteListener(this, task -> {
      if (task.isSuccessful()) sendAuthResult(true, firebaseAuth.getCurrentUser().getEmail(), null, null);
      else sendAuthResult(false, null, null, task.getException() == null ? "Login failed." : task.getException().getMessage());
    });
  }

  private void authReadyReset() { sendAuthResult(false, null, null, null); }\n\n  private void sendCurrentUser() {
    FirebaseUser user = firebaseAuth.getCurrentUser();
    sendAuthResult(user != null,
        user == null ? null : user.getEmail(),
        user == null ? null : user.getDisplayName(), null);
  }

  private class ApiBridge {
    @JavascriptInterface public void googleSignIn() {
      runOnUiThread(() -> startGoogleSignIn());
    }
    @JavascriptInterface public void googleSignOut() {
      runOnUiThread(() -> {
        firebaseAuth.signOut();
        sendAuthResult(false, null, null, null);
      });
    }
    @JavascriptInterface public void getAuthState() {
      runOnUiThread(() -> sendCurrentUser());
    }
    @JavascriptInterface public void request(String query, String id) {
      executor.execute(() -> {
        if (query.startsWith("f=get_email_address")) cookieManager.getCookieStore().removeAll();
        int code = 0; String response;
        try {
          URL url = new URL("https://api.guerrillamail.com/ajax.php?" + query);
          HttpURLConnection c = (HttpURLConnection) url.openConnection();
          c.setRequestMethod("GET"); c.setConnectTimeout(20000); c.setReadTimeout(25000);
          c.setRequestProperty("Accept", "application/json");
          c.setRequestProperty("User-Agent", "TempMailAndroid/1.0");
          code = c.getResponseCode();
          InputStream in = code >= 200 && code < 400 ? c.getInputStream() : c.getErrorStream();
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          if (in != null) { byte[] b = new byte[4096]; int n; while ((n = in.read(b)) != -1) out.write(b, 0, n); }
          response = out.toString("UTF-8"); c.disconnect();
        } catch (Exception e) {
          response = "{\"error\":" + org.json.JSONObject.quote(e.getMessage() == null ? "Network error" : e.getMessage()) + "}";
        }
        final int status = code; final String result = response;
        runOnUiThread(() -> web.evaluateJavascript("window.__nativeResponse(" + org.json.JSONObject.quote(id) + "," + status + "," + org.json.JSONObject.quote(result) + ")", null));
      });
    }
  }

  @Override protected void onDestroy() {
    executor.shutdownNow();
    if (web != null) { web.removeJavascriptInterface("NativeApi"); web.destroy(); web = null; }
    super.onDestroy();
  }
}
