package android.media.audio.common;

@VintfStability
parcelable HeadTracking {
  @Backing(type="byte") @VintfStability
  enum Mode {
    OTHER = 0,
    DISABLED = 1,
    RELATIVE_WORLD = 2,
    RELATIVE_SCREEN = 3,
  }
  @Backing(type="byte") @VintfStability
  enum ConnectionMode {
    FRAMEWORK_PROCESSED = 0,
    DIRECT_TO_SENSOR_SW = 1,
    DIRECT_TO_SENSOR_TUNNEL = 2,
  }
  @VintfStability
  union SensorData {
    float[6] headToStage = {0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f};
  }
}



