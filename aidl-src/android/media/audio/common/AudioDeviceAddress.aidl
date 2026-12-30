package android.media.audio.common;

@VintfStability
union AudioDeviceAddress {
  @utf8InCpp String id = "";
  byte[] mac;
  byte[] ipv4;
  int[] ipv6;
  int[] alsa;
}


