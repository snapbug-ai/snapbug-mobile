# Snapbug WebRTC Transport public API
-keep class io.snapbug.sdk.transport.webrtc.WebRtcTransport { *; }

# libjingle_peerconnection resolves org.webrtc classes by name over JNI on load
# (WebRtcClassLoader first); R8 renaming or stripping them aborts the process.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
