package android.media.audio.common;

@VintfStability
parcelable AudioConfigBase {
  int sampleRate;
  android.media.audio.common.AudioChannelLayout channelMask;
  android.media.audio.common.AudioFormatDescription format;
}


