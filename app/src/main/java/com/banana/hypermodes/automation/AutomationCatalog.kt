package com.banana.hypermodes.automation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.banana.hypermodes.R

/**
 * 自动化操作目录 —— 应用所有可执行操作的单一事实来源。
 *
 * UI 操作选择器、块类型映射、默认参数都从这里派生，保证新增操作只需改这一处。
 */
object AutomationCatalog {

    /** 操作分组（对应选择器里的分类标签）。 */
    enum class Category(@StringRes val labelRes: Int) {
        TRIGGER(R.string.triggers_section),
        SYSTEM_CONTROL(R.string.automation_category_system_control),
        DISPLAY(R.string.automation_category_display),
        DEVICE(R.string.automation_category_device),
        MODE(R.string.automation_category_mode),
        APP(R.string.apps),
        CONTROL_FLOW(R.string.automation_category_control_flow),
        LOGIC(R.string.automation_category_logic),
        CONDITION(R.string.automation_category_condition)
    }

    /**
     * 目录条目：与 [BlockType.id] 一一对应。
     * @param hidden 为 true 时不在 UI 选择器中显示（仅用于动态/内部类型，
     *             但仍需存在于目录保证 BlockType 与 catalog 的完备性一致）。
     */
    data class Entry(
        val id: String,
        val name: String, // Canonical label for compatibility with saved and exported blocks.
        @StringRes val nameRes: Int,
        val icon: String,
        val iconColor: Color,
        @StringRes val descriptionRes: Int,
        val category: Category,
        val hidden: Boolean = false
    )

    val entries: List<Entry> = listOf(
        // ==================== 触发条件 ====================
        Entry("trigger_time", "时间触发", R.string.automation_action_trigger_time, "⏰", Color(0xFFFF9500), R.string.automation_action_trigger_time_desc, Category.TRIGGER),
        Entry("trigger_wifi", "WiFi 触发", R.string.automation_action_trigger_wifi, "📶", Color(0xFF007AFF), R.string.automation_action_trigger_wifi_desc, Category.TRIGGER),
        Entry("trigger_bluetooth", "蓝牙设备触发", R.string.automation_action_trigger_bluetooth, "🔵", Color(0xFF007AFF), R.string.automation_action_trigger_bluetooth_desc, Category.TRIGGER),
        Entry("trigger_battery", "电量触发", R.string.automation_action_trigger_battery, "🔋", Color(0xFF34C759), R.string.automation_action_trigger_battery_desc, Category.TRIGGER),
        Entry("trigger_charging", "充电触发", R.string.automation_action_trigger_charging, "🔌", Color(0xFF34C759), R.string.automation_action_trigger_charging_desc, Category.TRIGGER),
        Entry("trigger_network", "网络触发", R.string.automation_action_trigger_network, "🌐", Color(0xFF34C759), R.string.automation_action_trigger_network_desc, Category.TRIGGER),
        Entry("trigger_music", "音乐触发", R.string.automation_action_trigger_music, "🎵", Color(0xFFFF2D55), R.string.automation_action_trigger_music_desc, Category.TRIGGER),
        Entry("trigger_app", "应用触发", R.string.automation_action_trigger_app, "📱", Color(0xFF5E5CE6), R.string.automation_action_trigger_app_desc, Category.TRIGGER),
        Entry("trigger_day_of_week", "星期触发", R.string.automation_action_trigger_day_of_week, "📅", Color(0xFFFF9500), R.string.automation_action_trigger_day_of_week_desc, Category.TRIGGER),
        Entry("trigger_location", "位置触发", R.string.location_trigger, "📍", Color(0xFF34C759), R.string.automation_action_trigger_location_desc, Category.TRIGGER),
        Entry("trigger_alarm", "闹钟触发", R.string.automation_action_trigger_alarm, "⏰", Color(0xFFFF9500), R.string.automation_action_trigger_alarm_desc, Category.TRIGGER),
        Entry("trigger_screen", "屏幕触发", R.string.automation_action_trigger_screen, "🖥️", Color(0xFF30B0C7), R.string.automation_action_trigger_screen_desc, Category.TRIGGER),
        Entry("trigger_sun", "日出日落触发", R.string.automation_action_trigger_sun, "🌅", Color(0xFFFF9500), R.string.automation_action_trigger_sun_desc, Category.TRIGGER),
        Entry("trigger_holiday", "节假日触发", R.string.automation_action_trigger_holiday, "🎉", Color(0xFFFF3B30), R.string.automation_action_trigger_holiday_desc, Category.TRIGGER),
        Entry("trigger_nfc", "NFC 标签触发", R.string.automation_action_trigger_nfc, "📇", Color(0xFF30B0C7), R.string.automation_action_trigger_nfc_desc, Category.TRIGGER),

        // ==================== 系统控制 ====================
        Entry("toggle_wifi", "WiFi", R.string.wifi_control, "📶", Color(0xFF007AFF), R.string.wifi_control_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_bluetooth", "蓝牙", R.string.bluetooth_control, "🔵", Color(0xFF007AFF), R.string.bluetooth_control_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_mobile_data", "移动数据", R.string.automation_action_toggle_mobile_data, "📡", Color(0xFF34C759), R.string.automation_action_toggle_mobile_data_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_airplane", "飞行模式", R.string.airplane_mode, "✈️", Color(0xFFFF9500), R.string.automation_action_toggle_airplane_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_hotspot", "个人热点", R.string.hotspot_control, "📲", Color(0xFF5856D6), R.string.hotspot_control_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_nfc", "NFC", R.string.automation_action_toggle_nfc, "📇", Color(0xFF30B0C7), R.string.automation_action_toggle_nfc_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_gps", "定位", R.string.mode_symbol_location, "📍", Color(0xFF34C759), R.string.automation_action_toggle_gps_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_flashlight", "手电筒", R.string.automation_action_toggle_flashlight, "🔦", Color(0xFFFFCC00), R.string.automation_action_toggle_flashlight_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_auto_rotate", "自动旋转", R.string.automation_action_toggle_auto_rotate, "🔄", Color(0xFF8E8E93), R.string.automation_action_toggle_auto_rotate_desc, Category.SYSTEM_CONTROL),
        Entry("toggle_battery_saver", "省电模式", R.string.mode_symbol_battery_saver, "🔋", Color(0xFF34C759), R.string.automation_action_toggle_battery_saver_desc, Category.SYSTEM_CONTROL),
        Entry("set_silent_mode", "静音", R.string.silent_mode, "🔇", Color(0xFFFF3B30), R.string.automation_action_set_silent_mode_desc, Category.SYSTEM_CONTROL),
        Entry("set_dnd", "勿扰模式", R.string.setting_dnd, "🔕", Color(0xFFFF3B30), R.string.automation_action_set_dnd_desc, Category.SYSTEM_CONTROL),
        Entry("adjust_volume", "调节音量", R.string.automation_action_adjust_volume, "🔊", Color(0xFFFF9500), R.string.automation_action_adjust_volume_desc, Category.SYSTEM_CONTROL),
        Entry("adjust_brightness", "调节亮度", R.string.automation_action_adjust_brightness, "💡", Color(0xFFFFCC00), R.string.automation_action_adjust_brightness_desc, Category.SYSTEM_CONTROL),
        Entry("set_auto_brightness", "自动亮度", R.string.automation_action_set_auto_brightness, "☀️", Color(0xFFFFCC00), R.string.automation_action_set_auto_brightness_desc, Category.SYSTEM_CONTROL),
        Entry("speak", "朗读文本", R.string.automation_action_speak, "🗣️", Color(0xFF5856D6), R.string.automation_action_speak_desc, Category.SYSTEM_CONTROL),

        // ==================== 显示 ====================
        Entry("set_dark_mode", "深色模式", R.string.automation_action_set_dark_mode, "🌙", Color(0xFF5E5CE6), R.string.automation_action_set_dark_mode_desc, Category.DISPLAY),
        Entry("set_grayscale", "灰度模式", R.string.grayscale_mode, "⬜", Color(0xFF8E8E93), R.string.grayscale_mode_desc, Category.DISPLAY),
        Entry("set_raise_to_wake", "抬腕亮屏", R.string.raise_to_wake, "🤚", Color(0xFF30B0C7), R.string.raise_to_wake_desc, Category.DISPLAY),
        Entry("set_wake_for_notifications", "通知亮屏", R.string.wake_for_notifications, "🔔", Color(0xFF30B0C7), R.string.wake_for_notifications_desc, Category.DISPLAY),
        Entry("set_eye_care", "纸质护眼", R.string.eye_care_mode, "📖", Color(0xFF34C759), R.string.automation_action_set_eye_care_desc, Category.DISPLAY),
        Entry("set_refresh_rate", "屏幕刷新率", R.string.automation_action_set_refresh_rate, "⚡", Color(0xFFFF9500), R.string.refresh_rate_option_desc, Category.DISPLAY),
        Entry("set_adaptive_refresh_rate_pro", "自适应刷新率 Pro", R.string.adaptive_refresh_rate_pro, "🚀", Color(0xFF5856D6), R.string.automation_action_set_adaptive_refresh_rate_pro_desc, Category.DISPLAY),
        Entry("set_aod", "息屏显示", R.string.aod_option, "🕐", Color(0xFF30B0C7), R.string.aod_option_desc, Category.DISPLAY),

        // ==================== 设备 ====================
        Entry("set_performance_mode", "性能模式", R.string.performance_mode, "🏎️", Color(0xFFFF9500), R.string.automation_action_set_performance_mode_desc, Category.DEVICE),
        Entry("set_5g", "5G", R.string.automation_action_set_5g, "📶", Color(0xFF34C759), R.string.five_g_network_desc, Category.DEVICE),
        Entry("set_preferred_sim", "默认数据卡", R.string.preferred_sim, "📱", Color(0xFF007AFF), R.string.preferred_sim_desc, Category.DEVICE),
        Entry("set_motion_sickness_relief", "防晕车", R.string.motion_sickness_relief, "🎢", Color(0xFF34C759), R.string.automation_action_set_motion_sickness_relief_desc, Category.DEVICE),

        // ==================== 模式 ====================
        Entry("set_mode", "切换模式", R.string.automation_action_set_mode, "🌙", Color(0xFF5E5CE6), R.string.automation_action_set_mode_desc, Category.MODE),

        // ==================== 应用 ====================
        Entry("open_app", "打开 App", R.string.automation_action_open_app, "📱", Color(0xFF5E5CE6), R.string.automation_action_open_app_desc, Category.APP),
        Entry("suspend_apps", "暂停应用", R.string.setting_pause_apps, "⏸️", Color(0xFF5856D6), R.string.automation_action_suspend_apps_desc, Category.APP),
        Entry("unsuspend_apps", "恢复应用", R.string.automation_action_unsuspend_apps, "▶️", Color(0xFF34C759), R.string.automation_action_unsuspend_apps_desc, Category.APP),
        // 发送意图由已导入的意图动态生成；保留隐藏条目保证 BlockType 完备性
        Entry("send_intent", "应用意图", R.string.automation_action_send_intent, "📨", Color(0xFF5856D6), R.string.automation_action_send_intent_desc, Category.APP, hidden = true),

        // 第三方应用操作由已发现的 SDK 应用动态生成；保留隐藏条目保证 BlockType 完备性
        Entry("third_party_action", "第三方应用", R.string.third_party_apps, "🔌", Color(0xFF5856D6), R.string.third_party_action_desc, Category.APP, hidden = true),

        // ==================== 控制流 ====================
        Entry("if_condition", "如果条件判断", R.string.automation_action_if_condition, "🔀", Color(0xFF34C759), R.string.automation_action_if_condition_desc, Category.CONTROL_FLOW),
        Entry("repeat_count", "重复 N 次", R.string.automation_action_repeat_count, "🔁", Color(0xFF5856D6), R.string.automation_action_repeat_count_desc, Category.CONTROL_FLOW),
        Entry("wait", "等待", R.string.automation_action_wait, "⏱️", Color(0xFFFF9500), R.string.automation_action_wait_desc, Category.CONTROL_FLOW),
        Entry("comment", "注释", R.string.automation_action_comment, "💬", Color(0xFF8E8E93), R.string.automation_action_comment_desc, Category.CONTROL_FLOW),

        // ==================== 逻辑 ====================
        Entry("and_condition", "并且（全部满足）", R.string.automation_action_and_condition, "➕", Color(0xFF007AFF), R.string.automation_action_and_condition_desc, Category.LOGIC),
        Entry("or_condition", "或者（任一满足）", R.string.automation_action_or_condition, "〰️", Color(0xFF007AFF), R.string.automation_action_or_condition_desc, Category.LOGIC),
        Entry("trigger_intent", "当收到意图时", R.string.automation_action_trigger_intent, "🔔", Color(0xFF5856D6), R.string.automation_action_trigger_intent_desc, Category.TRIGGER),

        // ==================== 条件判断 ====================
        Entry("check_wifi", "WiFi 状态", R.string.automation_action_check_wifi, "📶", Color(0xFF30B0C7), R.string.automation_action_check_wifi_desc, Category.CONDITION),
        Entry("check_bluetooth", "蓝牙状态", R.string.automation_action_check_bluetooth, "🔵", Color(0xFF30B0C7), R.string.automation_action_check_bluetooth_desc, Category.CONDITION),
        Entry("check_battery", "检查电量", R.string.automation_action_check_battery, "🔋", Color(0xFF30B0C7), R.string.automation_action_check_battery_desc, Category.CONDITION),
        Entry("check_charging", "充电状态", R.string.automation_action_check_charging, "🔌", Color(0xFF34C759), R.string.automation_action_check_charging_desc, Category.CONDITION),
        Entry("check_time", "检查时间范围", R.string.automation_action_check_time, "🕐", Color(0xFF30B0C7), R.string.automation_action_check_time_desc, Category.CONDITION),
        Entry("check_day_of_week", "检查星期", R.string.automation_action_check_day_of_week, "📅", Color(0xFFFF9500), R.string.automation_action_check_day_of_week_desc, Category.CONDITION),
        Entry("check_screen", "屏幕状态", R.string.automation_action_check_screen, "🖥️", Color(0xFF30B0C7), R.string.automation_action_check_screen_desc, Category.CONDITION),
        Entry("check_airplane", "飞行模式状态", R.string.automation_action_check_airplane, "✈️", Color(0xFFFF9500), R.string.automation_action_check_airplane_desc, Category.CONDITION),
        Entry("check_dnd_state", "勿扰模式状态", R.string.automation_action_check_dnd_state, "🔕", Color(0xFFFF3B30), R.string.automation_action_check_dnd_state_desc, Category.CONDITION),
        Entry("check_silent", "静音模式状态", R.string.automation_action_check_silent, "🔇", Color(0xFFFF3B30), R.string.automation_action_check_silent_desc, Category.CONDITION),
        Entry("check_mobile_data", "移动数据状态", R.string.automation_action_check_mobile_data, "📡", Color(0xFF34C759), R.string.automation_action_check_mobile_data_desc, Category.CONDITION),
        Entry("check_network_type", "检查网络类型", R.string.automation_action_check_network_type, "🌐", Color(0xFF34C759), R.string.automation_action_check_network_type_desc, Category.CONDITION),
        Entry("check_music_playing", "音乐播放状态", R.string.automation_action_check_music_playing, "🎵", Color(0xFFFF2D55), R.string.automation_action_check_music_playing_desc, Category.CONDITION),
        Entry("check_app_foreground", "检查应用前台", R.string.automation_action_check_app_foreground, "📱", Color(0xFF5E5CE6), R.string.automation_action_check_app_foreground_desc, Category.CONDITION),
        Entry("check_auto_rotate", "自动旋转状态", R.string.automation_action_check_auto_rotate, "🔄", Color(0xFF8E8E93), R.string.automation_action_check_auto_rotate_desc, Category.CONDITION),
        Entry("check_hotspot", "热点状态", R.string.automation_action_check_hotspot, "📲", Color(0xFF5856D6), R.string.automation_action_check_hotspot_desc, Category.CONDITION),
        Entry("check_nfc", "NFC 状态", R.string.automation_action_check_nfc, "📇", Color(0xFF30B0C7), R.string.automation_action_check_nfc_desc, Category.CONDITION),
        Entry("check_gps", "定位状态", R.string.automation_action_check_gps, "📍", Color(0xFF34C759), R.string.automation_action_check_gps_desc, Category.CONDITION),
        Entry("check_volume", "检查音量", R.string.automation_action_check_volume, "🔊", Color(0xFFFF9500), R.string.automation_action_check_volume_desc, Category.CONDITION),
        Entry("check_brightness", "检查亮度", R.string.automation_action_check_brightness, "💡", Color(0xFFFFCC00), R.string.automation_action_check_brightness_desc, Category.CONDITION)
    )

    private val byIdMap: Map<String, Entry> = entries.associateBy { it.id }

    /** 非隐藏条目：用于 UI 选择器。 */
    val visibleEntries: List<Entry> get() = entries.filter { !it.hidden }

    /** 按分类分组的非隐藏条目（保持目录顺序）：用于 UI 选择器。 */
    fun grouped(): Map<Category, List<Entry>> = visibleEntries.groupBy { it.category }

    /** 按分类分组的全部条目（包含隐藏条目，用于测试/内部使用）。 */
    fun allGrouped(): Map<Category, List<Entry>> = entries.groupBy { it.category }

    fun byId(id: String): Entry? = byIdMap[id]
}

