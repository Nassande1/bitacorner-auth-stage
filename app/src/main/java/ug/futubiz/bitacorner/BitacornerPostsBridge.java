package ug.futubiz.bitacorner;

import android.webkit.WebView;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

/** Bounded authenticated Timeline bridge; never accepts UID, path, query, or author from JS. */
final class BitacornerPostsBridge {
    interface TrustedPage { boolean isActive(); }
    private static final int MAX_POSTS=50, MAX_BODY_CODEPOINTS=280;
    private final FirebaseAuth auth; private final FirebaseFirestore firestore; private final WebView web;
    private final TrustedPage trustedPage; private final BridgeOwnerPolicy.Session session;
    BitacornerPostsBridge(FirebaseAuth auth, FirebaseFirestore firestore, WebView web, TrustedPage trustedPage, BridgeOwnerPolicy.Session session) {
        this.auth=auth; this.firestore=firestore; this.web=web; this.trustedPage=trustedPage; this.session=session;
    }
    public void loadTimeline(String requestId) {
        final FirebaseUser user=ownerForCall(requestId); if(user==null)return;
        if(!PostsReleaseGate.isEnabled()){emit(user.getUid(),requestId,"blocked_rules_unverified","Posts are disabled until matching Firestore rules are tested and verified.",null);return;}
        final String uid=user.getUid();
        firestore.collection("posts").orderBy("createdAt", Query.Direction.DESCENDING).limit(MAX_POSTS).get(Source.SERVER)
          .addOnSuccessListener(snapshot->{ if(!stillOwner(uid))return; JSONArray posts=new JSONArray();
            for(DocumentSnapshot doc:snapshot.getDocuments()){Map<String,Object> data=doc.getData(); if(!validPost(data)){emit(uid,requestId,"invalid_document","A post had an unexpected format; the feed was not displayed.",null);return;}
              JSONObject item=new JSONObject(); try{item.put("body",(String)data.get("body"));item.put("createdAtMillis",((Timestamp)data.get("createdAt")).toDate().getTime());}catch(org.json.JSONException impossible){emit(uid,requestId,"error","Posts could not be displayed.",null);return;} posts.put(item); }
            emit(uid,requestId,"loaded",posts.length()==0?"No posts yet.":"",posts);
          }).addOnFailureListener(error->{if(stillOwner(uid))emit(uid,requestId,"error","Posts could not be loaded. Check the connection and try again.",null);});
    }
    public void createPost(String requestId,String body) {
        final FirebaseUser user=ownerForCall(requestId);if(user==null)return;
        if(!PostsReleaseGate.isEnabled()){emit(user.getUid(),requestId,"blocked_rules_unverified","Posting is disabled until matching Firestore rules are tested and verified.",null);return;}
        final String uid=user.getUid(), text=body==null?"":body.trim(); int length=text.codePointCount(0,text.length());
        if(length<1||length>MAX_BODY_CODEPOINTS){emit(uid,requestId,"invalid_input","A post must contain 1–280 characters.",null);return;}
        if(!stillOwner(uid))return;
        Map<String,Object> post=new HashMap<>();post.put("authorUid",uid);post.put("body",text);post.put("createdAt",FieldValue.serverTimestamp());
        firestore.collection("posts").add(post).addOnSuccessListener(reference->{if(stillOwner(uid))emit(uid,requestId,"created","Post created.",null);})
          .addOnFailureListener(error->{if(stillOwner(uid))emit(uid,requestId,"error","Post was not created. Check the connection and try again.",null);});
    }
    private FirebaseUser ownerForCall(String requestId){
        if(!validRequest(requestId)||web==null||trustedPage==null||!trustedPage.isActive()||auth==null||firestore==null||session==null)return null;
        FirebaseUser user=auth.getCurrentUser();if(user==null||user.getUid()==null||user.getUid().isEmpty()){
          if(BridgeOwnerPolicy.mayReportSignedOut(session))emit(null,requestId,"signed_out","Sign in to view or create posts.",null);return null;}
        return stillOwner(user.getUid())?user:null;
    }
    private boolean stillOwner(String uid){if(uid==null||auth==null||trustedPage==null||!trustedPage.isActive())return false;FirebaseUser current=auth.getCurrentUser();
        return current!=null&&uid.equals(current.getUid())&&BridgeOwnerPolicy.isAuthorized(session,uid);}
    private static boolean validRequest(String id){return id!=null&&id.matches("[A-Za-z0-9_-]{1,64}");}
    private static boolean validPost(Map<String,Object> data){
        if(data==null||data.size()!=3||!data.containsKey("authorUid")||!data.containsKey("body")||!data.containsKey("createdAt"))return false;
        Object author=data.get("authorUid"),body=data.get("body"),created=data.get("createdAt");
        if(!(author instanceof String)||((String)author).isEmpty()||!(body instanceof String)||!(created instanceof Timestamp))return false;
        int length=((String)body).codePointCount(0,((String)body).length());return length>0&&length<=MAX_BODY_CODEPOINTS;
    }
    private void emit(String uid,String requestId,String status,String message,JSONArray posts){
        if(web==null||!validRequest(requestId))return;JSONObject result=new JSONObject();
        try{result.put("requestId",requestId);result.put("status",status);result.put("message",message==null?"":message);if(posts!=null)result.put("posts",posts);}catch(org.json.JSONException ignored){return;}
        String js="window.bitacornerNativePostsState&&window.bitacornerNativePostsState("+result+");";
        web.post(()->{if(uid==null?BridgeOwnerPolicy.mayReportSignedOut(session):stillOwner(uid))web.evaluateJavascript(js,null);});
    }
}
