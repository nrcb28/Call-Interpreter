# Experimental app-to-app audio relay

The relay forwards fixed-size encrypted frames between exactly two authorized peers. It does not interpret calls, generate AI responses, record audio, or accept PSTN/SIP calls.

Deploy behind a correctly configured TLS reverse proxy with a publicly trusted certificate. Expose only the TLS endpoint (wss://); do not expose port 8000 directly. Do not log request Authorization headers, room secrets or media. Run one worker/replica for this prototype because rooms are process-local. Configure reverse-proxy connection and IP limits before public exposure.

Build and run:
```sh
docker build -t call-interpreter-relay backend
docker run --rm -p 127.0.0.1:8000:8000 call-interpreter-relay
```

Local tests:
```sh
cd backend
python -m pip install -r requirements-test.txt
python -m pytest -q
```

Protocol: create a fresh high-entropy invite per call. Clients derive an authentication key and a distinct AES-GCM media key. The server verifies the room digest and auth token, allows two connections, emits waiting/ready/peer_left, then forwards opaque 668-byte frames. This is a custom experimental transport, not WebRTC, SIP or an audited end-to-end encryption protocol. Do not use for sensitive production calls until independent security and reliability review. TLS remains mandatory.

Invitations are retired for 24 hours after the last peer leaves, in bounded process-local memory. Restarting the process loses this retirement list, and expiry allows reuse. Clients must generate a new invitation every time. A persistent shared revocation store is required before multi-instance production deployment.

The optional Android WebRTC lab uses `/v1/rtc/{room_id}` for bounded two-peer SDP/ICE signaling, with separate room lifecycle and invitation retirement. Server sees signaling metadata and must be trusted for its integrity; media is DTLS-SRTP between WebRTC peers. The Docker WS maximum is now 32 KiB for SDP; the PCM endpoint still strictly accepts only 668-byte frames. Use one process, TLS and connection limits. No TURN infrastructure is provided.
