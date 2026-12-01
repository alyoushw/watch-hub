<?php
/**
 * Plugin Name: FaselHD API Sync
 * Description: Notify the independent FaselHD API when published movies, series or episodes change.
 * Version: 1.0.0
 */
if (!defined('ABSPATH')) { exit; }
add_action('admin_menu', function () {
    add_options_page('FaselHD API', 'FaselHD API', 'manage_options', 'faselhd-api-sync', function () {
        if (!current_user_can('manage_options')) { return; }
        echo '<div class="wrap"><h1>FaselHD API</h1><form method="post" action="options.php">';
        settings_fields('faselhd_api_sync');
        echo '<p>مفتاح ADMIN_API_KEY من خدمة FaselHD المستقلة في Render</p><input type="password" name="faselhd_api_key" value="' . esc_attr(get_option('faselhd_api_key', '')) . '" class="regular-text" autocomplete="off">';
        submit_button();
        echo '</form><p>تُرسل تغييرات الأفلام والمسلسلات والحلقات تلقائياً بعد الحفظ. يعتمد التسليم على تشغيل WP-Cron، ويعيد المحاولة عند تعذر الوصول.</p></div>';
    });
});
add_action('admin_init', function () {
    register_setting('faselhd_api_sync', 'faselhd_api_key', array('type'=>'string','sanitize_callback'=>'sanitize_text_field','show_in_rest'=>false));
});
function faselhd_api_queue_post($post_id) {
    if (wp_is_post_revision($post_id) || wp_is_post_autosave($post_id)) { return; }
    if (get_post_status($post_id) !== 'publish' || !in_array(get_post_type($post_id), array('fho_movie','fho_series','fho_episode'), true)) { return; }
    $url = get_permalink($post_id);
    if (!$url || wp_parse_url($url, PHP_URL_HOST) !== 'faselhd.courses') { return; }
    $args = array($url, 0);
    if (!wp_next_scheduled('faselhd_api_deliver', $args)) { wp_schedule_single_event(time()+15, 'faselhd_api_deliver', $args); }
}
add_action('save_post', 'faselhd_api_queue_post', 100);
add_action('updated_post_meta', function ($meta_id, $post_id) { faselhd_api_queue_post($post_id); }, 100, 2);
add_action('added_post_meta', function ($meta_id, $post_id) { faselhd_api_queue_post($post_id); }, 100, 2);
add_action('faselhd_api_deliver', function ($url, $attempt) {
    $key = get_option('faselhd_api_key', '');
    if (!$key) { return; }
    $result = wp_remote_post('https://faselhd-api-xdl2.onrender.com/api/v1/admin/site-update', array(
        'timeout'=>15, 'redirection'=>0,
        'headers'=>array('Content-Type'=>'application/json','x-api-key'=>$key),
        'body'=>wp_json_encode(array('url'=>$url))
    ));
    $code = is_wp_error($result) ? 0 : wp_remote_retrieve_response_code($result);
    if (($code < 200 || $code >= 300) && $attempt < 5) {
        wp_schedule_single_event(time()+300, 'faselhd_api_deliver', array($url, $attempt+1));
    }
}, 10, 2);
