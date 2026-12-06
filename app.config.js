const distribution = process.env.MOBILE_AGENT_DISTRIBUTION === "play" ? "play" : "direct";

module.exports = ({ config }) => ({
  ...config,
  android: {
    ...config.android,
    package:
      distribution === "play"
        ? "com.buttercode.mobileagent"
        : "com.buttercode.mobileagent.direct",
  },
  extra: {
    ...config.extra,
    distribution,
  },
});
