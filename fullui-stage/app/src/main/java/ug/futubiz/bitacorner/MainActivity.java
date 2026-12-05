package ug.futubiz.bitacorner;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Native Firebase sign-in wrapper around the unchanged full Bitacorner UI. */
public final class MainActivity extends Activity {
    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String APP_PAGE = "/assets/bitacorner.html";
    private static final String AUTH_SCHEME = "bitacorner-auth";

    private WebView web;
    private FirebaseAuth auth;
    private CredentialManager credentialManager;
    private String webClientId;
    private boolean configured;
    private CancellationSignal signInCancellation;
    private long signInOperation = -1L;
    private static final AuthOperationGate AUTH_GATE = new AuthOperationGate();

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(0xffffffff);
        getWindow().setNavigationBarColor(0xffffffff);
        credentialManager = CredentialManager.create(this);
        configured = initializeFirebase();
        webClientId = getString(R.string.google_web_client_id);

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
        settings.setGeolocationEnabled(false);
        settings.setDatabaseEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!request.isForMainFrame()) return true;
                if (isAuthAction(uri)) {
                    if (request.hasGesture()) dispatchAuthAction(uri);
                    return true;
                }
                return !isTrustedPage(uri);
            }

            // Deliberately refuse legacy callbacks: they do not expose main-frame or gesture state.
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (request.isForMainFrame() && "GET".equals(request.getMethod()) && isTrustedPage(uri)) {
                    try {
                        return new WebResourceResponse("text/html", "UTF-8", 200, "OK", null,
                                getAssets().open("bitacorner-prototype.html"));
                    } catch (Exception ignored) { }
                }
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null,
                        new ByteArrayInputStream(new byte[0]));
            }

            @Override public void onPageFinished(WebView view, String url) {
                Uri uri = Uri.parse(url);
                if (!isTrustedPage(uri)) return;
                if (!configured) {
                    sendPageState("setup_required", "Firebase and Google OAuth configuration is not installed.");
                } else if (auth != null && auth.getCurrentUser() != null && !AUTH_GATE.isFirebaseMutationPending()) {
                    sendPageState("signed_in", "");
                } else {
                    sendPageState("signed_out", "");
                }
            }
        });
        setContentView(web);
        loadFullUi();
    }

    private boolean initializeFirebase() {
        String appId = getString(R.string.firebase_application_id);
        String apiKey = getString(R.string.firebase_api_key);
        String projectId = getString(R.string.firebase_project_id);
        if (appId.startsWith("REPLACE_") || apiKey.startsWith("REPLACE_") || projectId.startsWith("REPLACE_") ||
                appId.trim().isEmpty() || apiKey.trim().isEmpty() || projectId.trim().isEmpty()) return false;
        try {
            FirebaseOptions options = new FirebaseOptions.Builder()
                    .setApplicationId(appId).setApiKey(apiKey).setProjectId(projectId).build();
            FirebaseApp app = FirebaseApp.initializeApp(getApplicationContext(), options);
            if (app == null) return false;
            auth = FirebaseAuth.getInstance(app);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean isTrustedAsset(Uri uri) {
        return uri != null && "https".equals(uri.getScheme()) && APP_HOST.equals(uri.getHost()) &&
                (uri.getPort() == -1 || uri.getPort() == 443) && uri.getUserInfo() == null;
    }

    private boolean isTrustedPage(Uri uri) {
        return isTrustedAsset(uri) && APP_PAGE.equals(uri.getPath()) && uri.getQuery() == null && uri.getFragment() == null;
    }

    private boolean isAuthAction(Uri uri) {
        if (uri == null || !AUTH_SCHEME.equals(uri.getScheme()) || uri.getPort() != -1 ||
                uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return false;
        String path = uri.getPath();
        return (path == null || path.isEmpty() || "/".equals(path)) &&
                ("google".equals(uri.getHost()) || "signout".equals(uri.getHost()));
    }

    private void dispatchAuthAction(Uri uri) {
        if ("google".equals(uri.getHost())) beginGoogleSignIn();
        else if ("signout".equals(uri.getHost())) signOut();
    }

    private void loadFullUi() {
        web.loadUrl("https://" + APP_HOST + APP_PAGE);
    }

    private void beginGoogleSignIn() {
        if (!configured || auth == null || webClientId == null || webClientId.startsWith("REPLACE_") || webClientId.trim().isEmpty()) {
            sendPageState("setup_required", "Firebase and Google OAuth configuration is required before sign-in.");
            return;
        }
        final long operation = AUTH_GATE.begin();
        if (operation < 0L) {
            sendPageState("signing_in", "A sign-in request is still completing. Try again shortly.");
            return;
        }
        signInOperation = operation;
        sendPageState("signing_in", "Choose a Google account to continue.");
        GetGoogleIdOption option = new GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build();
        GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();
        final CancellationSignal cancellation = new CancellationSignal();
        signInCancellation = cancellation;
        try {
            credentialManager.getCredentialAsync(this, request, cancellation,
                    command -> new Handler(Looper.getMainLooper()).post(command),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override public void onResult(GetCredentialResponse result) {
                            clearCancellation(cancellation);
                            if (!AUTH_GATE.isCurrent(operation)) return;
                            acceptGoogleCredential(result.getCredential(), operation);
                        }
                        @Override public void onError(@NonNull GetCredentialException e) {
                            clearCancellation(cancellation);
                            if (AUTH_GATE.finishBeforeFirebaseMutation(operation)) {
                                clearOperation(operation);
                                sendPageState("error", "Google sign-in was canceled or could not complete.");
                            }
                        }
                    });
        } catch (RuntimeException ignored) {
            clearCancellation(cancellation);
            if (AUTH_GATE.finishBeforeFirebaseMutation(operation)) {
                clearOperation(operation);
                sendPageState("error", "Google sign-in could not start. Check Google Play services and try again.");
            }
        }
    }

    private void acceptGoogleCredential(Credential credential, long operation) {
        if (!(credential instanceof CustomCredential) ||
                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            if (AUTH_GATE.finishBeforeFirebaseMutation(operation)) {
                clearOperation(operation);
                sendPageState("error", "Google did not return a supported sign-in credential.");
            }
            return;
        }
        try {
            GoogleIdTokenCredential google = GoogleIdTokenCredential.createFrom(credential.getData());
            AuthCredential firebaseCredential = GoogleAuthProvider.getCredential(google.getIdToken(), null);
            if (!AUTH_GATE.startFirebaseMutation(operation)) return;
            auth.signInWithCredential(firebaseCredential).addOnCompleteListener(task -> runOnUiThread(() -> {
                boolean current = AUTH_GATE.finishFirebaseMutation(operation);
                clearOperation(operation);
                if (!current) {
                    // A sign-out/teardown won the race. Do not let this stale Task restore a session.
                    if (auth != null) auth.signOut();
                    return;
                }
                if (task.isSuccessful() && task.getResult() != null && task.getResult().getUser() != null) {
                    sendPageState("signed_in", "");
                } else {
                    sendPageState("error", "Firebase could not verify this Google account. Check provider setup and try again.");
                }
            }));
        } catch (GoogleIdTokenParsingException | RuntimeException ignored) {
            if (AUTH_GATE.finishBeforeFirebaseMutation(operation)) {
                clearOperation(operation);
                sendPageState("error", "Google returned an invalid sign-in response.");
            } else if (AUTH_GATE.isFirebaseMutationPending()) {
                boolean current = AUTH_GATE.finishFirebaseMutation(operation);
                clearOperation(operation);
                if (!current && auth != null) auth.signOut();
                else sendPageState("error", "Firebase sign-in could not start. Please try again.");
            }
        }
    }

    private void clearCancellation(CancellationSignal cancellation) {
        if (signInCancellation == cancellation) signInCancellation = null;
    }

    private void clearOperation(long operation) {
        if (signInOperation == operation) signInOperation = -1L;
    }

    private void signOut() {
        AUTH_GATE.invalidate();
        signInOperation = -1L;
        if (signInCancellation != null) signInCancellation.cancel();
        signInCancellation = null;
        if (auth != null) auth.signOut();
        sendPageState("signed_out", "");
        try {
            credentialManager.clearCredentialStateAsync(new ClearCredentialStateRequest(), null,
                    command -> new Handler(Looper.getMainLooper()).post(command),
                    new CredentialManagerCallback<Void, ClearCredentialException>() {
                        @Override public void onResult(Void result) { }
                        @Override public void onError(@NonNull ClearCredentialException e) { }
                    });
        } catch (RuntimeException ignored) { }
    }

    private void sendPageState(String state, String message) {
        if (web == null || isDestroyed()) return;
        String js = "window.bitacornerNativeAuthState&&window.bitacornerNativeAuthState(" +
                JSONObject.quote(state) + "," + JSONObject.quote(message == null ? "" : message) + ");";
        runOnUiThread(() -> {
            if (web != null && !isDestroyed()) web.evaluateJavascript(js, null);
        });
    }

    @Override protected void onDestroy() {
        if (signInOperation >= 0L) AUTH_GATE.invalidate();
        signInOperation = -1L;
        if (signInCancellation != null) signInCancellation.cancel();
        signInCancellation = null;
        if (web != null) {
            web.stopLoading();
            web.removeJavascriptInterface("Android");
            web.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() { super.onBackPressed(); }
}package ug.futubiz.bitacorner;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.credentials.ClearCredentialStateRequest;
import androidx.credentials.Credential;
import androidx.credentials.CredentialManager;
import androidx.credentials.CredentialManagerCallback;
import androidx.credentials.CustomCredential;
import androidx.credentials.GetCredentialRequest;
import androidx.credentials.GetCredentialResponse;
import androidx.credentials.exceptions.ClearCredentialException;
import androidx.credentials.exceptions.GetCredentialException;

import com.google.android.libraries.identity.googleid.GetGoogleIdOption;
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential;
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.GoogleAuthProvider;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** Native Firebase sign-in wrapper around the unchanged full Bitacorner UI. */
public final class MainActivity extends Activity {
    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String APP_PAGE = "/assets/bitacorner.html";
    private static final String AUTH_SCHEME = "bitacorner-auth";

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
        webClientId = getString(R.string.google_web_client_id);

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
        settings.setGeolocationEnabled(false);
        settings.setDatabaseEnabled(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!request.isForMainFrame()) return true;
                if (isAuthAction(uri)) {
                    if (request.hasGesture()) dispatchAuthAction(uri);
                    return true;
                }
                return !isTrustedPage(uri);
            }

            // Deliberately refuse legacy callbacks: they do not expose main-frame or gesture state.
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (isTrustedAsset(uri)) return null;
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null,
                        new ByteArrayInputStream(new byte[0]));
            }

            @Override public void onPageFinished(WebView view, String url) {
                Uri uri = Uri.parse(url);
                if (!isTrustedPage(uri)) return;
                if (!configured) {
                    sendPageState("setup_required", "Firebase and Google OAuth configuration is not installed.");
                } else if (auth != null && auth.getCurrentUser() != null) {
                    sendPageState("signed_in", "");
                } else {
                    sendPageState("signed_out", "");
                }
            }
        });
        setContentView(web);
        loadFullUi();
    }

    private boolean initializeFirebase() {
        String appId = getString(R.string.firebase_application_id);
        String apiKey = getString(R.string.firebase_api_key);
        String projectId = getString(R.string.firebase_project_id);
        if (appId.startsWith("REPLACE_") || apiKey.startsWith("REPLACE_") || projectId.startsWith("REPLACE_") ||
                appId.trim().isEmpty() || apiKey.trim().isEmpty() || projectId.trim().isEmpty()) return false;
        try {
            FirebaseOptions options = new FirebaseOptions.Builder()
                    .setApplicationId(appId).setApiKey(apiKey).setProjectId(projectId).build();
            FirebaseApp app = FirebaseApp.initializeApp(getApplicationContext(), options);
            if (app == null) return false;
            auth = FirebaseAuth.getInstance(app);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private boolean isTrustedAsset(Uri uri) {
        return uri != null && "https".equals(uri.getScheme()) && APP_HOST.equals(uri.getHost()) &&
                (uri.getPort() == -1 || uri.getPort() == 443) && uri.getUserInfo() == null;
    }

    private boolean isTrustedPage(Uri uri) {
        return isTrustedAsset(uri) && APP_PAGE.equals(uri.getPath()) && uri.getQuery() == null && uri.getFragment() == null;
    }

    private boolean isAuthAction(Uri uri) {
        if (uri == null || !AUTH_SCHEME.equals(uri.getScheme()) || uri.getPort() != -1 ||
                uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null) return false;
        String path = uri.getPath();
        return (path == null || path.isEmpty() || "/".equals(path)) &&
                ("google".equals(uri.getHost()) || "signout".equals(uri.getHost()));
    }

    private void dispatchAuthAction(Uri uri) {
        if ("google".equals(uri.getHost())) beginGoogleSignIn();
        else if ("signout".equals(uri.getHost())) signOut();
    }

    private void loadFullUi() {
        try (InputStream in = getAssets().open("bitacorner-prototype.html");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
            web.loadDataWithBaseURL("https://" + APP_HOST + APP_PAGE, out.toString("UTF-8"), "text/html", "UTF-8", null);
        } catch (Exception ignored) {
            android.widget.TextView error = new android.widget.TextView(this);
            error.setText("Could not load Bitacorner.");
            setContentView(error);
        }
    }

    private void beginGoogleSignIn() {
        if (signInPending) return;
        if (!configured || auth == null || webClientId == null || webClientId.startsWith("REPLACE_") || webClientId.trim().isEmpty()) {
            sendPageState("setup_required", "Firebase and Google OAuth configuration is required before sign-in.");
            return;
        }
        signInPending = true;
        sendPageState("signing_in", "Choose a Google account to continue.");
        GetGoogleIdOption option = new GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(false)
                .setAutoSelectEnabled(false)
                .build();
        GetCredentialRequest request = new GetCredentialRequest.Builder().addCredentialOption(option).build();
        signInCancellation = new CancellationSignal();
        try {
            credentialManager.getCredentialAsync(this, request, signInCancellation,
                    command -> new Handler(Looper.getMainLooper()).post(command),
                    new CredentialManagerCallback<GetCredentialResponse, GetCredentialException>() {
                        @Override public void onResult(GetCredentialResponse result) {
                            signInCancellation = null;
                            acceptGoogleCredential(result.getCredential());
                        }
                        @Override public void onError(@NonNull GetCredentialException e) {
                            signInPending = false;
                            signInCancellation = null;
                            sendPageState("error", "Google sign-in was canceled or could not complete.");
                        }
                    });
        } catch (RuntimeException ignored) {
            signInPending = false;
            signInCancellation = null;
            sendPageState("error", "Google sign-in could not start. Check Google Play services and try again.");
        }
    }

    private void acceptGoogleCredential(Credential credential) {
        if (!(credential instanceof CustomCredential) ||
                !GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(credential.getType())) {
            signInPending = false;
            sendPageState("error", "Google did not return a supported sign-in credential.");
            return;
        }
        try {
            GoogleIdTokenCredential google = GoogleIdTokenCredential.createFrom(credential.getData());
            AuthCredential firebaseCredential = GoogleAuthProvider.getCredential(google.getIdToken(), null);
            auth.signInWithCredential(firebaseCredential).addOnCompleteListener(this, task -> {
                signInPending = false;
                if (task.isSuccessful() && task.getResult() != null && task.getResult().getUser() != null) {
                    sendPageState("signed_in", "");
                } else {
                    sendPageState("error", "Firebase could not verify this Google account. Check provider setup and try again.");
                }
            });
        } catch (GoogleIdTokenParsingException | RuntimeException ignored) {
            signInPending = false;
            sendPageState("error", "Google returned an invalid sign-in response.");
        }
    }

    private void signOut() {
        if (signInCancellation != null) signInCancellation.cancel();
        signInCancellation = null;
        signInPending = false;
        if (auth != null) auth.signOut();
        sendPageState("signed_out", "");
        try {
            credentialManager.clearCredentialStateAsync(new ClearCredentialStateRequest(), null,
                    command -> new Handler(Looper.getMainLooper()).post(command),
                    new CredentialManagerCallback<Void, ClearCredentialException>() {
                        @Override public void onResult(Void result) { }
                        @Override public void onError(@NonNull ClearCredentialException e) { }
                    });
        } catch (RuntimeException ignored) { }
    }

    private void sendPageState(String state, String message) {
        if (web == null) return;
        String js = "window.bitacornerNativeAuthState&&window.bitacornerNativeAuthState(" +
                JSONObject.quote(state) + "," + JSONObject.quote(message == null ? "" : message) + ");";
        runOnUiThread(() -> {
            if (web != null) web.evaluateJavascript(js, null);
        });
    }

    @Override protected void onDestroy() {
        if (signInCancellation != null) signInCancellation.cancel();
        signInPending = false;
        if (web != null) {
            web.stopLoading();
            web.removeJavascriptInterface("Android");
            web.removeAllViews();
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() { super.onBackPressed(); }
}
