from pathlib import Path
import unittest

SOURCE = (Path(__file__).parents[1] / "app/src/main/java/ug/futubiz/bitacorner/authstage/MainActivity.java").read_text()


class LocalWebViewChecks(unittest.TestCase):
    def test_page_is_loaded_from_exact_local_asset_url(self):
        self.assertIn('LOCAL_PAGE_URL = "https://appassets.androidplatform.net/assets/bitacorner.html"', SOURCE)
        self.assertIn("web.loadUrl(LOCAL_PAGE_URL);", SOURCE)
        self.assertIn('getAssets().open("bitacorner-prototype.html")', SOURCE)
        self.assertNotIn("loadDataWithBaseURL", SOURCE)
        self.assertNotIn("loadData(", SOURCE)

    def test_only_exact_main_frame_get_is_served(self):
        self.assertIn("request.isForMainFrame()", SOURCE)
        self.assertIn('"GET".equals(request.getMethod())', SOURCE)
        self.assertIn("LOCAL_PAGE_URL.equals(uri.toString())", SOURCE)
        self.assertIn('new WebResourceResponse("text/html", "UTF-8", 200, "OK", headers, html)', SOURCE)

    def test_all_other_requests_fail_closed_and_file_access_stays_off(self):
        self.assertIn("return blockedResponse();", SOURCE)
        self.assertIn('new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked"', SOURCE)
        self.assertIn("settings.setAllowFileAccess(false);", SOURCE)
        self.assertIn("settings.setAllowContentAccess(false);", SOURCE)
        self.assertNotIn("file://", SOURCE)

    def test_google_firebase_auth_flow_is_still_present(self):
        self.assertIn("GoogleAuthProvider.getCredential", SOURCE)
        self.assertIn("signInWithCredential", SOURCE)
        self.assertIn('getAssets().open("bitacorner-firebase.json")', SOURCE)
        self.assertIn("auth.signOut()", SOURCE)


if __name__ == "__main__":
    unittest.main(verbosity=2)
