import os,base64,json,sys
from pathlib import Path
from xml.etree import ElementTree as ET
try:
 raw=base64.b64decode(os.environ["BITACORNER_TEST_FIREBASE_JSON_B64"],validate=True)
 cfg=json.loads(raw)
 assert cfg["project_info"]["project_id"] == "bitacorner-isolated-test-2026"
 c=[c for c in cfg["client"] if c["client_info"]["android_client_info"]["package_name"] == "ug.futubiz.bitacorner.profiletest"]
 assert len(c)==1
 c=c[0]
 vals={"firebase_application_id":c["client_info"]["mobilesdk_app_id"],"firebase_api_key":c["api_key"][0]["current_key"],"firebase_project_id":cfg["project_info"]["project_id"],"google_web_client_id":next(o["client_id"] for o in c["oauth_client"] if o["client_type"]==3)}
 assert all(isinstance(v,str) and v.strip() for v in vals.values())
 target=Path("app/src/main/res/values/auth_config.xml")
 assert "REPLACE_WITH_" in target.read_text()
 root=ET.Element("resources")
 for k,v in vals.items(): ET.SubElement(root,"string",name=k,translatable="false").text=v
 target.write_bytes(ET.tostring(root,encoding="utf-8",xml_declaration=True))
 print("Isolated config package and project verified")
except Exception:
 print("ERROR: isolated configuration missing, invalid or for a different app; refusing build",file=sys.stderr);sys.exit(1)
