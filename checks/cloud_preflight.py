"""Read-only MailAlert deployment checks. Never print API keys or account tokens."""
import argparse
import json
import re
import sys
from pathlib import Path
from urllib.parse import urlsplit

root=Path(__file__).resolve().parents[1]
def read(path):
    return json.loads(path.read_text(encoding="utf-8"))

def validate(project, config, client, endpoint, sha):
    def check(value, message):
        if not value:
            raise ValueError(message)
    info=config["project_info"]
    check(project == info["project_id"],"Wrong Firebase project")
    sender=str(info["project_number"])
    check(sender.isdigit(),"Missing Firebase sender number")
    package="app.mailalert"
    android=next((c for c in config["client"] if c.get("client_info",{}).get("android_client_info",{}).get("package_name")==package),None)
    check(android,"Missing Android app registration")
    check(android["client_info"]["mobilesdk_app_id"].startswith(f'1:{sender}:android:'),"Firebase app ID mismatch")
    check(any(k.get("current_key") for k in android.get("api_key",[])),"No Android API key")
    check(bool(re.fullmatch(sender+r'-[a-zA-Z0-9_-]+\.apps\.googleusercontent\.com',client)),"Web client ID is missing or belongs to another project")
    oauth=android.get("oauth_client",[])
    check(any(c.get("client_type")==3 and c.get("client_id")==client for c in oauth),"Web client not found in Firebase config. Verify in Cloud and refresh the config.")
    digest=sha.lower().replace(":","")
    check(bool(re.fullmatch("[a-f0-9]{40}",digest)),"Invalid signing SHA-1 format")
    check(any(c.get("client_type")==1 and c.get("android_info",{}).get("package_name")==package and c["android_info"].get("certificate_hash","").lower().replace(":","")==digest for c in oauth),"Signing certificate is not in Firebase config. Check Android OAuth and refresh the config.")
    check(endpoint==f'https://asia-south1-{project}.cloudfunctions.net/register' and urlsplit(endpoint).scheme=='https',"Verify the canonical register function URL and project before sending identity tokens.")
    return True

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("--project",required=True)
    parser.add_argument("--android-config",required=True,type=Path)
    parser.add_argument("--web-client",required=True)
    parser.add_argument("--register-url",required=True)
    parser.add_argument("--sha1",required=True)
    args=parser.parse_args()
    try:
        validate(args.project,read(args.android_config),args.web_client,args.register_url,args.sha1)
    except (ValueError,KeyError,TypeError,AttributeError,OSError) as exc:
        print("Preflight blocked:",str(exc) if type(exc) is ValueError else "Check the Firebase Android configuration file.",file=sys.stderr)
        sys.exit(1)
    print("Local identifiers match. Live API activation, billing, OAuth approval and delivery still require verification.")
