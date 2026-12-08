/// Windows 11 EcoQoS (Efficiency Mode) ve süreç öncelik optimizasyonu.
///
/// Ana Rust sürecini Windows Thread Director üzerinden arka plan WebSocket, tepsi ve
/// zamanlayıcı görevleri için E-core (Verimlilik Çekirdekleri) kümesine yönlendirir.
/// WebView2 GPU kompozitörü kapatılmaz; desteklemeyen eski sistemlerde sessizce fallback yapar.
#[cfg(windows)]
pub fn enable_eco_qos() {
    use windows::Win32::System::Threading::{
        GetCurrentProcess, ProcessPowerThrottling, SetPriorityClass, SetProcessInformation,
        NORMAL_PRIORITY_CLASS, PROCESS_POWER_THROTTLING_CURRENT_VERSION,
        PROCESS_POWER_THROTTLING_EXECUTION_SPEED, PROCESS_POWER_THROTTLING_STATE,
    };

    unsafe {
        let handle = GetCurrentProcess();
        let state = PROCESS_POWER_THROTTLING_STATE {
            Version: PROCESS_POWER_THROTTLING_CURRENT_VERSION,
            ControlMask: PROCESS_POWER_THROTTLING_EXECUTION_SPEED,
            StateMask: PROCESS_POWER_THROTTLING_EXECUTION_SPEED,
        };
        let _ = SetProcessInformation(
            handle,
            ProcessPowerThrottling,
            (&state as *const PROCESS_POWER_THROTTLING_STATE).cast(),
            std::mem::size_of::<PROCESS_POWER_THROTTLING_STATE>() as u32,
        );
        // EcoQoS açıkken GPU kompozitör ve pencere tepkilerinin akıcılığını korumak için NORMAL öncelik korunur.
        let _ = SetPriorityClass(handle, NORMAL_PRIORITY_CLASS);
    }
}

#[cfg(not(windows))]
pub fn enable_eco_qos() {}

#[cfg(test)]
mod tests {
    use super::enable_eco_qos;

    #[test]
    fn enable_eco_qos_does_not_panic() {
        enable_eco_qos();
    }
}
