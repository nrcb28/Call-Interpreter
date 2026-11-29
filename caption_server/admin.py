"""Run on the private ASR server itself; admin API stays on loopback."""
import argparse
import getpass
import json
import urllib.request
import urllib.error

def main():
    parser=argparse.ArgumentParser(description=__doc__)
    sub=parser.add_subparsers(dest="action",required=True)
    issue=sub.add_parser("issue")
    issue.add_argument("--ttl",type=int,default=900)
    issue.add_argument("--scope",choices=["caption","translate"],action="append",required=True)
    sub.add_parser("revoke")
    args=parser.parse_args()
    root=getpass.getpass("Administrative token: ")
    if args.action=="issue":
        path="/v1/sessions";payload={"scopes":args.scope,"ttl":args.ttl}
    else:
        path="/v1/sessions/revoke";payload={"token":getpass.getpass("Session token to revoke: ")}
    req=urllib.request.Request("http://127.0.0.1:8766"+path,data=json.dumps(payload).encode(),
        headers={"Authorization":"Bearer "+root,"Content-Type":"application/json"},method="POST")
    try:
        # Explicit loopback; bypass inherited proxy environment.
        opener=urllib.request.build_opener(urllib.request.ProxyHandler({}))
        with opener.open(req,timeout=10) as response:
            result=json.load(response)
        if args.action=="issue":
            print("Temporary session token (share privately, do not log):",result["token"])
            print("Expires in seconds:",result["expires_in"])
        else:print("Session revoked.")
    except (urllib.error.URLError,ValueError,KeyError):
        print("Operation failed; check the local service and credentials.")
        return 1
    return 0
if __name__=="__main__":raise SystemExit(main())
