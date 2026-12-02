package com.banana.hypermodes.automation

import android.content.Context
import android.content.res.Resources
import com.banana.hypermodes.R
import com.banana.hypermodes.ui.AutomationAction

internal fun AutomationCatalog.Category.localizedLabel(resources: Resources): String = resources.getString(labelRes)

internal fun AutomationCatalog.Entry.toAutomationAction() = AutomationAction(
    id = id,
    name = name,
    icon = icon,
    iconColor = iconColor
)

internal fun AutomationAction.localizedName(resources: Resources): String =
    AutomationCatalog.byId(id)?.let { resources.getString(it.nameRes) } ?: name

internal fun AutomationAction.localizedDescription(resources: Resources): String =
    AutomationCatalog.byId(id)?.let { resources.getString(it.descriptionRes) } ?: description

internal fun AutomationAction.matchesQuery(resources: Resources, query: String): Boolean =
    localizedName(resources).contains(query, ignoreCase = true) ||
        localizedDescription(resources).contains(query, ignoreCase = true) ||
        name.contains(query, ignoreCase = true)

fun AutomationBlock.localizedLabel(context: Context): String {
    val entry = AutomationCatalog.byId(type.id) ?: return label
    if (label.isNotBlank() && label != entry.name) return label
    if (type == BlockType.SendIntent || type == BlockType.TriggerIntent) {
        val intentName = parameters.filterIsInstance<BlockParameter.StringParam>()
            .firstOrNull { it.key == "intentName" }?.value
        if (!intentName.isNullOrBlank() && intentName == label) return label
    }
    return context.getString(entry.nameRes)
}

private val defaultParameterLabels by lazy {
    BlockType.all.associateWith { type -> defaultParametersFor(type).associate { it.key to it.label } }
}

// Keep localized captions out of the persisted and exported automation schema.
fun BlockParameter.localizedLabel(context: Context, type: BlockType): String {
    val defaultLabel = defaultParameterLabels[type]?.get(key) ?: return label
    if (label.isNotBlank() && label != defaultLabel) return label
    return parameterLabelResources[defaultLabel]?.let { context.getString(it) } ?: label
}

private val parameterLabelResources = mapOf(
    "广播 Action" to R.string.automation_param_broadcast_action,
    "触发条件" to R.string.triggers_section,
    "重复次数" to R.string.automation_param_repeat_count,
    "星期" to R.string.automation_param_day_of_week,
    "蓝牙设备" to R.string.automation_param_bluetooth_device,
    "结束时间 (HH:mm)" to R.string.automation_param_end_time,
    "事件" to R.string.automation_param_event,
    "意图名称" to R.string.automation_param_intent_name,
    "类型" to R.string.automation_param_type,
    "闹钟标签（可选）" to R.string.automation_param_alarm_label,
    "纬度" to R.string.automation_param_latitude,
    "纬度（可选）" to R.string.automation_param_latitude_optional,
    "亮度" to R.string.automation_param_brightness,
    "亮度百分比" to R.string.automation_param_brightness_percent,
    "勿扰级别" to R.string.automation_param_dnd_level,
    "电量百分比" to R.string.automation_param_battery_percent,
    "音量" to R.string.automation_param_volume,
    "音量百分比" to R.string.automation_param_volume_percent,
    "经度" to R.string.automation_param_longitude,
    "经度（可选）" to R.string.automation_param_longitude_optional,
    "性能模式" to R.string.performance_mode,
    "模式 ID" to R.string.automation_param_mode_id,
    "偏移（分钟）" to R.string.automation_param_offset,
    "比较运算符" to R.string.automation_param_operator,
    "应用包名" to R.string.intent_package,
    "应用包名（逗号分隔）" to R.string.automation_param_packages,
    "半径（米）" to R.string.automation_param_radius,
    "刷新率" to R.string.automation_param_refresh_rate,
    "重复" to R.string.repeat_label,
    "等待秒数" to R.string.automation_param_wait_seconds,
    "数据卡" to R.string.preferred_sim,
    "WiFi 名称 (SSID)" to R.string.automation_param_ssid,
    "开始时间 (HH:mm)" to R.string.automation_param_start_time,
    "充电状态" to R.string.automation_action_check_charging,
    "屏幕状态" to R.string.automation_action_check_screen,
    "期望状态" to R.string.automation_param_expected_state,
    "模式" to R.string.automation_category_mode,
    "状态" to R.string.automation_param_state,
    "音乐状态" to R.string.automation_param_music_state,
    "音量类型" to R.string.automation_param_volume_stream,
    "标签 ID（十六进制，留空匹配任意）" to R.string.automation_param_tag_id,
    "朗读文本" to R.string.automation_action_speak,
    "网络类型" to R.string.automation_param_network_type
)

fun String.localizedAutomationChoice(context: Context): String =
    automationChoiceResource()?.let { context.getString(it) } ?: this

internal fun String.automationChoiceResource(): Int? = choiceResources[this]

private val choiceResources = mapOf(
    "WiFi" to R.string.wifi_control,
    "亮屏" to R.string.automation_choice_screen_on,
    "仅优先" to R.string.dnd_priority,
    "仅闹钟" to R.string.dnd_alarms,
    "低于" to R.string.battery_below,
    "停止充电" to R.string.automation_choice_stop_charging,
    "停止播放" to R.string.automation_choice_stop_playing,
    "充满电" to R.string.automation_choice_fully_charged,
    "关闭" to R.string.automation_choice_off,
    "周一至周五" to R.string.automation_choice_monday_to_friday,
    "周末" to R.string.automation_choice_weekends,
    "均衡" to R.string.performance_balanced,
    "大于" to R.string.automation_choice_greater,
    "媒体" to R.string.automation_choice_media,
    "完全静音" to R.string.dnd_none,
    "小于" to R.string.automation_choice_less,
    "工作日" to R.string.automation_choice_workdays,
    "已加入" to R.string.automation_choice_joined,
    "已加入或断开连接" to R.string.automation_choice_join_or_disconnect,
    "已断开连接" to R.string.automation_choice_disconnected,
    "已连接" to R.string.automation_choice_connected,
    "已连接或断开连接" to R.string.automation_choice_connect_or_disconnect,
    "开启" to R.string.automation_choice_on,
    "开始充电" to R.string.automation_choice_start_charging,
    "开始播放" to R.string.automation_choice_start_playing,
    "性能" to R.string.performance_high,
    "无网络" to R.string.automation_choice_no_network,
    "日出" to R.string.automation_choice_sunrise,
    "日落" to R.string.automation_choice_sunset,
    "每天" to R.string.automation_choice_daily,
    "浅色" to R.string.automation_choice_light,
    "深色" to R.string.automation_choice_dark,
    "灭屏" to R.string.automation_choice_screen_off,
    "省电" to R.string.performance_power_save,
    "离开" to R.string.location_transition_leave,
    "移动数据" to R.string.automation_action_toggle_mobile_data,
    "等于" to R.string.battery_equal,
    "节假日" to R.string.holiday_kind_holiday,
    "解锁" to R.string.automation_choice_unlocked,
    "进入" to R.string.location_transition_arrive,
    "通知" to R.string.automation_choice_notification,
    "铃声" to R.string.automation_choice_ringtone,
    "锁定" to R.string.automation_choice_locked,
    "闹钟" to R.string.automation_choice_alarm,
    "高于" to R.string.battery_above
)
