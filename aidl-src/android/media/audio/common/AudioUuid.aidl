package android.media.audio.common;

@VintfStability
parcelable AudioUuid {
  int timeLow;
  int timeMid;
  int timeHiAndVersion;
  int clockSeq;
  byte[] node;
}


