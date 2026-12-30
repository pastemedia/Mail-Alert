package app.mailalert

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

private val labelResources = mapOf(
    "Banks" to R.string.label_banks,
    "Privacy" to R.string.label_privacy,
    "Cash flow" to R.string.label_cash_flow,
    "Account" to R.string.label_account,
    "All accounts" to R.string.label_all_accounts,
    "Connect your Gmail" to R.string.label_connect_gmail,
    "Continue with Google" to R.string.label_continue_google,
    "Alert types" to R.string.label_alert_types,
    "Mailboxes" to R.string.label_mailboxes,
    "Notification language" to R.string.label_notification_language,
    "Unread" to R.string.label_unread,
    "Pinned" to R.string.label_pinned,
    "Archived" to R.string.label_archived,
    "Cancel" to R.string.label_cancel,
    "Close" to R.string.label_close,
    "Save limits" to R.string.label_save_limits,
    "Copy code" to R.string.label_copy_code,
    "Name" to R.string.label_name,
    "Amount ₹" to R.string.label_amount,
    "Merchant" to R.string.label_merchant,
    "Category" to R.string.label_category,
    "Additional senders" to R.string.label_additional_senders,
    "Refund" to R.string.label_refund,
    "Home" to R.string.label_home,
    "Inbox" to R.string.label_inbox,
    "Rules" to R.string.label_rules,
    "Settings" to R.string.label_settings,
    "Reports" to R.string.label_reports,
    "Recent transactions" to R.string.label_recent_transactions,
    "Enable notifications" to R.string.label_enable_notifications,
    "Try a notification" to R.string.label_try_notification,
    "Unlock history" to R.string.label_unlock_history,
    "Search" to R.string.label_search,
    "All" to R.string.label_all,
    "Save" to R.string.label_save,
    "Delete" to R.string.label_delete,
    "Debit" to R.string.label_debit,
    "Credit" to R.string.label_credit,
    "Today" to R.string.label_today,
    "Month" to R.string.label_month,
    "Week" to R.string.label_week,
    "Archive" to R.string.label_archive,
    "Restore" to R.string.label_restore,
    "Undo" to R.string.label_undo,
    "Ignored" to R.string.label_ignored,
    "Fast email alerts" to R.string.label_fast_delivery,
    "Storage and delivery" to R.string.label_storage_delivery,
    "Speaker controls" to R.string.label_speaker_controls,
    "Bills and subscriptions" to R.string.label_bills_subscriptions,
    "Payment speaker" to R.string.label_payment_speaker,
    "Alerts and insights" to R.string.label_alerts_insights,
    "Android delivery" to R.string.label_android_delivery,
    "About" to R.string.label_about,
    "Easy setup" to R.string.label_easy_setup,
    "Allow notifications" to R.string.label_allow_notifications,
    "Connect your Google account" to R.string.label_connect_google_account,
    "Fast alerts (optional)" to R.string.label_fast_alerts_optional,
    "Enable cloud push" to R.string.label_enable_cloud_push,
    "Disable cloud push" to R.string.label_disable_cloud_push,
    "Import google-services.json" to R.string.label_import_google_services,
    "Save & Verify" to R.string.label_save_verify,
    "Hide" to R.string.label_hide,
    "Open App Info" to R.string.label_open_app_info
)

/**
 * Resolves UI labels from Android `strings.xml` resources using the user's selected in-app language.
 */
fun Context.label(key: String): String {
    val resId = labelResources[key] ?: return key
    val locale = Locale.forLanguageTag(language)
    val localizedContext = createConfigurationContext(
        Configuration(resources.configuration).apply { setLocale(locale) }
    )
    return runCatching { localizedContext.getString(resId) }.getOrDefault(key)
}
