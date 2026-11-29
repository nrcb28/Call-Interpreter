"""Process-local scoped credentials. Root token never belongs in the application."""
import hashlib
import hmac
import re
import secrets
import time
from dataclasses import dataclass

TOKEN=re.compile(r"[A-Za-z0-9_-]{43}",re.ASCII)
SCOPES={"caption","translate"}
def digest(token):
    return hashlib.sha256(token.encode("ascii")).digest()
@dataclass
class Session:
    scopes:frozenset
    expiry:float
    credits:float
    updated:float
class SessionTokens:
    def __init__(self,root,clock=time.monotonic):
        if not TOKEN.fullmatch(root):raise ValueError("Invalid root token")
        self.root=digest(root);self.clock=clock;self.sessions={}
    @staticmethod
    def bearer(header):
        if not header.startswith("Bearer "):return None
        token=header[7:]
        return token if TOKEN.fullmatch(token) else None
    def admin(self,header):
        token=self.bearer(header)
        return token is not None and hmac.compare_digest(digest(token),self.root)
    def clean(self):
        now=self.clock()
        for key in list(self.sessions):
            if self.sessions[key].expiry<=now:del self.sessions[key]
    def issue(self,scopes,ttl):
        if not isinstance(scopes,list) or not scopes or any(not isinstance(s,str) or s not in SCOPES for s in scopes):
            raise ValueError("Invalid scopes")
        if type(ttl) is not int or not 60<=ttl<=3600:raise ValueError("Invalid TTL")
        self.clean()
        if len(self.sessions)>=128:raise OverflowError("Session capacity")
        token=secrets.token_urlsafe(32);now=self.clock()
        self.sessions[digest(token)]=Session(frozenset(scopes),now+ttl,4,now)
        return token
    def allow(self,header,scope,charge=True):
        token=self.bearer(header)
        if token is None:return 401
        self.clean();session=self.sessions.get(digest(token))
        if session is None:return 401
        if scope not in session.scopes:return 403
        if charge:
            now=self.clock()
            session.credits=min(4,session.credits+(now-session.updated)*0.5);session.updated=now
            if session.credits<1:return 429
            session.credits-=1
        return 200
    def revoke(self,token):
        if not isinstance(token,str) or not TOKEN.fullmatch(token):raise ValueError("Invalid token")
        self.sessions.pop(digest(token),None)
