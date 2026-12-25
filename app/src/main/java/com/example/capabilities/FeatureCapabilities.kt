package com.example.capabilities

import com.example.data.CapabilitySupport

data class FeatureCapabilityItem(
    val module: String,
    val feature: String,
    val status: CapabilitySupport,
    val note: String,
)

/**
 * Honest runtime capability status matrix declaring exactly what is genuinely
 * working on-device vs experimental vs unsupported in this APK build.
 */
object FeatureCapabilities {

    val items: List<FeatureCapabilityItem> = listOf(
        FeatureCapabilityItem(
            module = "Universal Camera",
            feature = "18 hãng (Axis → Yoosee, Panasonic, Honeywell, KBVISION, VIGI)",
            status = CapabilitySupport.SUPPORTED,
            note = "Mẫu URL RTSP/RTSPS, cổng ONVIF mặc định, gợi ý hãng và dò năng lực tự động.",
        ),
        FeatureCapabilityItem(
            module = "ONVIF & RTSP",
            feature = "ONVIF Profile S/T (Capabilities, Profiles, StreamUri, PTZ) & RTSP/HLS",
            status = CapabilitySupport.SUPPORTED,
            note = "WS-Security PasswordDigest + PasswordText, Media3 ExoPlayer, TCP/UDP, TLS rtsps/https.",
        ),
        FeatureCapabilityItem(
            module = "ONVIF Profile G",
            feature = "Tìm kiếm & phát lại thẻ nhớ trên camera (Edge Recording)",
            status = CapabilitySupport.UNSUPPORTED,
            note = "Chưa tích hợp SOAP RecordingSearch/Replay URI của Profile G.",
        ),
        FeatureCapabilityItem(
            module = "Next-Gen PTZ",
            feature = "8 hướng, Zoom, Home, Preset, Auto Return-to-Home (15/30/60s), Smart Patrol",
            status = CapabilitySupport.SUPPORTED,
            note = "Hỗ trợ ONVIF, Axis VAPIX, Hikvision ISAPI, Dahua/KBVISION CGI, Foscam CGI; không giả lập trên camera tĩnh.",
        ),
        FeatureCapabilityItem(
            module = "AI Auto Tracking",
            feature = "Bám đối tượng tự động bằng YOLO11 ONNX",
            status = CapabilitySupport.UNSUPPORTED,
            note = "Bản APK nhẹ không đóng gói ONNX Runtime & model .onnx để tránh nặng RAM/APK.",
        ),
        FeatureCapabilityItem(
            module = "Edge Computer Vision",
            feature = "Chuyển động, Bounding Box, Mờ (Laplacian), Che ống kính, Đổi cảnh, Màu HSV",
            status = CapabilitySupport.SUPPORTED,
            note = "Chạy 100% offline trên thiết bị từ frame TextureView thực tế (không gửi cloud).",
        ),
        FeatureCapabilityItem(
            module = "Smart Zones",
            feature = "Vượt vạch ảo (Line Crossing), Xâm nhập & Lảng vảng (Loitering)",
            status = CapabilitySupport.EXPERIMENTAL,
            note = "Dựa trên tâm vùng chuyển động pixel; độ chính xác phụ thuộc ánh sáng và rung camera.",
        ),
        FeatureCapabilityItem(
            module = "Command Center",
            feature = "Lưới 1 / 4 / 9 / 16 camera & Danh sách (tối đa 120 camera metadata)",
            status = CapabilitySupport.SUPPORTED,
            note = "Giới hạn bộ giải mã video đồng thời an toàn để tránh tràn RAM trên Android.",
        ),
        FeatureCapabilityItem(
            module = "Predictive Health",
            feature = "RTT, Jitter, Loss proxy, Xu hướng suy giảm, Chẩn đoán lỗi vs dự báo",
            status = CapabilitySupport.SUPPORTED,
            note = "Phân biệt rõ lỗi đã xác nhận và cảnh báo xu hướng dự báo từ dữ liệu đo thật.",
        ),
        FeatureCapabilityItem(
            module = "Self-Healing",
            feature = "Tự kết nối lại (Backoff), đổi TCP/UDP, hạ HD→SD & ghi Audit Log",
            status = CapabilitySupport.SUPPORTED,
            note = "Chỉ kích hoạt khôi phục an toàn do người dùng cho phép, không đụng cấu hình router.",
        ),
        FeatureCapabilityItem(
            module = "Network Intelligence",
            feature = "WS-Discovery multicast, Quét cổng /24, Benchmark TCP, Topology 2D",
            status = CapabilitySupport.SUPPORTED,
            note = "Hoạt động LAN-first không cần máy chủ trung gian.",
        ),
        FeatureCapabilityItem(
            module = "Smart Forensic Search",
            feature = "Tìm kiếm ngôn ngữ tự nhiên cục bộ, Liên kết sự kiện đa cam, Xuất CSV",
            status = CapabilitySupport.SUPPORTED,
            note = "Lọc trên metadata sự kiện thực tế đã lưu cục bộ (không suy đoán danh tính cá nhân).",
        ),
        FeatureCapabilityItem(
            module = "Camera Digital Twin",
            feature = "Bản đồ 2D, Nón góc nhìn FOV, Vùng mù, Đề xuất lắp đặt, Liên kết phối hợp",
            status = CapabilitySupport.SUPPORTED,
            note = "Tính toán hình học thực tế dựa trên vị trí và góc nhìn người dùng đặt.",
        ),
        FeatureCapabilityItem(
            module = "AI Camera Director",
            feature = "Đề xuất camera ưu tiên theo sự kiện & độ ổn định thực",
            status = CapabilitySupport.EXPERIMENTAL,
            note = "Xếp hạng cục bộ từ sự kiện chuyển động/cảnh báo và sức khỏe luồng gần nhất.",
        ),
        FeatureCapabilityItem(
            module = "Video Export (MP4)",
            feature = "Ghi hình & xuất clip MP4 kèm timestamp nhúng",
            status = CapabilitySupport.UNSUPPORTED,
            note = "Hiện hỗ trợ Snapshot JPEG vào Thư viện (Pictures/CCTVApp) và xuất báo cáo sự kiện CSV.",
        ),
        FeatureCapabilityItem(
            module = "Security",
            feature = "Keystore AES-256-GCM, RBAC (Admin/Operator/Viewer), PIN, Audit Logs",
            status = CapabilitySupport.SUPPORTED,
            note = "Mật khẩu mã hóa tại máy, tắt backup đám mây, không tự mở cổng router.",
        ),
    )
}
