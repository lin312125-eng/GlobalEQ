package android.media.audio.common;

@VintfStability
parcelable AudioConfig {
  android.media.audio.common.AudioConfigBase base;
  @nullable android.media.audio.common.AudioOffloadInfo offloadInfo;
  long frameCount;
}


