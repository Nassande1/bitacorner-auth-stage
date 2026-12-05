package ug.futubiz.bitacorner.authstage;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public final class MainActivity extends Activity {
    private static final String TAG = "BitacornerAuthStage";
    private static final String LOCAL_PAGE_URL = "https://appassets.androidplatform.net/assets/bitacorner.html";
    private WebView web;
    private FirebaseAuth auth;
    private CredentialManager credentialManager;
    private String webClientId;
    private boolean configured;
    private boolean signInPending;
    private CancellationSignal signInCancellation;

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(0xffffffff);
        getWindow().setNavigationBarColor(0xffffffff);
        credentialManager = CredentialManager.create(this);
        configured = initializeFirebase();

        web = new WebView(this);
        web.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if (configured && auth != null && auth.getCurrentUser() != null) {
                    sendPageState("signed_in", auth.getCurrentUser().getEmail(), "");
                } else if (!configured) {
                    sendPageState("setup_required", "", "Firebase Android configuration is required before sign-in.");
                }
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return routeUrl(request.getUrl());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return routeUrl(Uri.parse(url));
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (request.isForMainFrame() && "GET".equals(request.getMethod()) &&
                        LOCAL_PAGE_URL.equals(uri.toString())) {
                    try {
                        InputStream html = getAssets().open("bitacorner-prototype.html");
                        Map<String, String> headers = new HashMap<>();
                        headers.put("X-Content-Type-Options", "nosniff");
                        return new WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, html);
                    } catch (IOException e) {
                        Log.e(TAG, "Unable to serve staged local UI", e);
                    }
                }
                return blockedResponse();
            }
        });
        setContentView(web);
        web.loadUrl(LOCAL_PAGE_URL);
    }

    private static WebResourceResponse blockedResponse() {
        return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null,
                new ByteArrayInputStream(new byte[0]));
    }

    @Override protected void onDestroy() {
        if (signInCancellation != null) signInCancellation.cancel();
        signInPending = false;
        if (web != null) {
            web.stopLoading();
            web.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private boolean initializeFirebase() {
        try (java.io.InputStream in = getAssets().open("bitacorner-firebase.json");
             java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            JSONObject config = new JSONObject(out.toString("UTF-8"));
            String appId = config.getString("firebase_application_id");
            String apiKey = config.getString("firebase_api_key");
            String projectId = config.getString("firebase_project_id");
            webClientId = config.getString("google_web_client_id");
            if (appId.trim().isEmpty() || apiKey.trim().isEmpty() || projectId.trim().isEmpty() || webClientId.trim().isEmpty()) return false;
            FirebaseOptions options = new FirebaseOptions.Builder()
                    .setApplicationId(appId).setApiKey(apiKey).setProjectId(projectId).build();
            FirebaseApp app = FirebaseApp.initializeApp(getApplicationContext(), options);
            if (app == null) return false;
            auth = FirebaseAuth.getInstance(app);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Firebase configuration or initialization failed", e);
            return false;
        }
    }

    private boolean routeUrl(Uri uri) {
        if ("bitacorner-auth".equals(uri.getScheme())) {
            if ("google".equals(uri.getHost())) beginGoogleSignIn();
            else if ("signout".equals(uri.getHost())) signOut();
            return true;
        }
        return !"https".equals(uri.getScheme()) || !"appassets.androidplatform.net".equals(uri.getHost());
    }

    private void beginGoogleSignIn() {
        if (signInPending) return;
        if (!configured || webClientId == null || webClientId.startsWith("REPLACE_") || webClientId.trim().isEmpty()) {
            sendPageState("setup_required", "", "Firebase Android and Google Web client configuration is required.");
            return;
        }
        signInPending = true;
        sendPageState("signing_in", "", "Choose a Google account to continue.");
        GetGoogleIdOption googleOption = new GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build();
        GetCredentialRequest request = new GetCredentialRequest.Builder()
                .addCredentialOption(googleOption).build();
        signInCancellation = new CancellationSignal();
        try {
            credentialManager.getCredentialAsync(this, request, signInCancellation, getMainExecutor(),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override public void onResult(GetCredentialResponse result) {
                            signInCancellation = null;
                            acceptGoogleCredential(result.getCredential());
                        }
                        @Override public void onError(@NonNull GetCredentialException e) {
                            signInPending = false;
                            signInCancellation = null;
                            Log.w(TAG, "Credential Manager sign-in did not complete", e);
                            sendPageState("error", "", "Google sign-in was canceled or could not complete.");
                        }
                    });
        } catch (RuntimeException e) {
            signInPending = false;
            signInCancellation = null;
            Log.e(TAG, "Unable to start Credential Manager sign-in", e);
            sendPageState("error", "", "Google sign-in could not start. Check Google Play services and try again.");
        }
    }

    private void acceptGoogleCredential(Credential credential) {
        if (!(credential instanceof CustomCredential) ||
                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            signInPending = false;
            sendPageState("error", "", "Google did not return a supported sign-in credential.");
            return;
        }
        try {
            GoogleIdTokenCredential google = GoogleIdTokenCredential.createFrom(credential.getData());
            AuthCredential firebaseCredential = GoogleAuthProvider.getCredential(google.getIdToken(), null);
            sendPageState("signing_in", "", "Verifying your Google account with Firebase.");
            auth.signInWithCredential(firebaseCredential).addOnCompleteListener(this, task -> {
                signInPending = false;
                if (task.isSuccessful() && task.getResult() != null && task.getResult().getUser() != null) {
                    sendPageState("signed_in", task.getResult().getUser().getEmail(), "");
                } else {
                    Log.w(TAG, "Firebase sign-in failed", task.getException());
                    sendPageState("error", "", "Firebase could not verify this Google account. Check provider setup and try again.");
                }
            });
        } catch (RuntimeException e) {
            signInPending = false;
            Log.e(TAG, "Google ID token could not be parsed", e);
            sendPageState("error", "", "Google returned an invalid sign-in response.");
        }
    }

    private void signOut() {
        if (signInCancellation != null) signInCancellation.cancel();
        signInCancellation = null;
        signInPending = false;
        if (auth != null) auth.signOut();
        sendPageState("signed_out", "", "");
    }

    private void sendPageState(String state, String email, String message) {
        if (web == null) return;
        String js = "window.bitacornerNativeAuthState&&window.bitacornerNativeAuthState(" +
                JSONObject.quote(state) + "," + JSONObject.quote(email == null ? "" : email) + "," +
                JSONObject.quote(message == null ? "" : message) + ");";
        runOnUiThread(() -> web.evaluateJavascript(js, null));
    }

    @Override public void onBackPressed() { super.onBackPressed(); }
}
