package id.webtoapk.template;

/** Dipakai bila kelompok admob tidak dipilih: tanpa SDK iklan di APK. */
final class AdsEngineImpl implements AdsEngine {
    AdsEngineImpl(ProBridge bridge) {}

    @Override public boolean handle(String method, BridgeUtil.Args args, ProBridge.Cb cb) {
        cb.err("pro_group_not_enabled",
                "Kelompok Fitur Pro 'admob' tidak diaktifkan untuk aplikasi ini.");
        return true;
    }

    @Override public void destroy() {}
}
