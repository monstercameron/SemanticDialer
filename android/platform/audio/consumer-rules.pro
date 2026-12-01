# Shizuku starts the user service by class name, in its own process.
-keep class dev.smartdialer.platform.audio.service.CallAudioUserService {
    public <init>(android.content.Context);
}
