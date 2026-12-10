# Двойное нажатие Home на Android TV · 9 декабря 2026

На Sber проверены физическим пультом обе исходные точки. Android назначает двойному Home обзор недавних приложений, но во всех четырёх быстрых двойных сериях конечным окном был Proskurnin. Владелец подтвердил, что с главного экрана обзор не появлялся. Xiaomi в этой сессии был недоступен.

| Наблюдение | Sber SDX-43U4123B | Xiaomi MiTV-MSSP1/nino |
|---|---|---|
| Устройство, Android и лаунчер | Свежий ADB: SaluteTV / m7332_eu, Android 9, Standard 1.51.0/code96 | Из предыдущих снимков: Android 9, Universal 1.51.0/code96 |
| Build fingerprint | `MediaTek/m7332_eu/m7332_eu:9/PPR2.180905.006.A1/yankeqi12211211:userdebug/release-keys` | Архивный: `Xiaomi/nino/nino:9/PI/5925:user/release-keys` |
| mDoubleTapOnHomeBehavior | 1 · DOUBLE_TAP_HOME_RECENT_SYSTEM_UI | Значение текущей политики не получено |
| mLongPressOnHomeBehavior | 1 · LONG_PRESS_HOME_ALL_APPS | Значение текущей политики не получено |
| Системный получатель HOME | `local.proskurnin.homerouter/.HomeActivity` | В снимке после установки: `com.google.android.tvlauncher/.MainActivity` |
| Фильтрация клавиш и вендорские компоненты | VoiceKeyService подключена и запрашивает фильтрацию, HomeKeyService выключена. MediaTek HotKeyService запущена. Её участие в обработке Home не подтверждено | В снимке после установки включена только HomeKeyService. Текущие флаги, службы Xiaomi/PatchWall и фактический получатель не проверены |
| YouTube → Home ×1 / ×2 / ×3 | Физически: Proskurnin / Proskurnin (два повтора) / Proskurnin | Не измерено |
| Главный экран Proskurnin → Home ×1 / ×2 / ×3 | Физически: Proskurnin / Proskurnin (два повтора) / Proskurnin | Не измерено |

## Как прошли нажатия на Sber

Сверяли модель, код устройства и IP перед каждой операцией через ADB. У физического пульта 4B10 в активной раскладке скан-код 172 назначен на HOME. В аппаратной трассе видны пары DOWN/UP для KEY_HOMEPAGE. Во всех восьми контрольных сериях ActivityManager зафиксировал одну цепочку: UID 1000 запустил ACTION_MAIN/CATEGORY_HOME в HomeRouter, затем UID 10057 (HomeRouter) запустил `local.proskurnin.preview/.MainActivity`. Её же показали resumed activity и окно в фокусе. Между блоками владелец отдельно вышел из YouTube на главный экран, это нажатие в таблицу замеров не включено.

| Исходный экран | Жест | Удержание каждого нажатия, мс | Паузы от UP до следующего DOWN, мс |
|---|---|---|---|
| YouTube | Одинарное | 175 | — |
| YouTube | Двойное, два раза | 126 / 163 и 163 / 149 | 125 и 88 |
| YouTube | Тройное | 155 / 151 / 175 | 70 / 99 |
| Proskurnin | Одинарное | 238 | — |
| Proskurnin | Двойное, два раза | 163 / 200 и 175 / 176 | 100 и 75 |
| Proskurnin | Тройное | 175 / 151 / 175 | 100 / 99 |

В журнале Sber за контрольные серии — **0** сообщений `short HOME -> Proskurnin` и **0** `long HOME -> Google`. На этом ТВ наблюдаемый маршрут проходит через HOME-activity. В проверенных сериях не зарегистрирован старт RecentsActivity либо Google TV, и они не стали активным окном. Удержание как отдельный жест не испытывали.

Список включённых служб и журнал привязок сверены с действующими флагами, прочитанными системным запросом `getEnabledAccessibilityServiceList`. У VoiceKeyService флаги `0x20` (запрос фильтрации клавиш), у TextInputService веб-пульта — `0x50` (без фильтрации клавиш). При обычном Home код VoiceKeyService пропускает событие. На Sber установлен `com.mediatek.hotkey.dispatcher`, видна его запущенная HotKeyService. UID 1000 общий для системных компонентов, поэтому из записи запуска нельзя определить, какой именно из них распознал комбинацию. [Код службы клавиш](../builds/proskurnin-preview-v1/app/src/local/proskurnin/preview/VoiceKeyService.java) · [Код HomeRouter](../builds/proskurnin-home-router/app/src/local/proskurnin/homerouter/HomeActivity.java)

В AOSP Android 9 для двойного Home определены 0 (действие отсутствует) и 1 (переключить обзор недавних). Для удержания определены 0 (действие отсутствует), 1 (открыть все приложения) и 2 (ассистент). На Sber действие ALL_APPS имеет кандидатов Google AppsView и HomeRouter. SystemUI указывает Quickstep из `com.android.launcher3` как компонент обзора; такого пакета не было в списке установленных. При этом обработчик TOGGLE_RECENTS в SystemUI зарегистрирован. Точная причина расхождения между назначением и результатом физического двойного Home не установлена. [PhoneWindowManager, Android 9](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-9.0.0_r61/services/core/java/com/android/server/policy/PhoneWindowManager.java#L350)

## Xiaomi и выход из YouTube

ADB-транспорт отсутствовал, повторные подключения к известному порту завершились тайм-аутом. Отправить KEYCODE_WAKEUP по ADB не удалось; у владельца был доступ только к пульту Sber. Сон как причина недоступности не подтверждён. На Xiaomi не выполнялись физические и инъецированные серии, длительности и число сообщений в журнале неизвестны.

По коду установленной версии Xiaomi HomeKeyService обрабатывает короткий Home на UP, для удержания предусмотрены таймер 650 мс и системный признак long press. Специальная логика двойного нажатия относится к кнопке Mi. На Universal ветка удержания вызывает `otherHome()` и возвращается до строки лога `long HOME -> Google`. Короткая строка может появиться также при перенаправлении с системного Home. Для диагностики ложного Google нужны аппаратные DOWN/UP, журнал запусков и окно в фокусе на доступном Xiaomi. Случай выхода из YouTube на Xiaomi остаётся открытым. [HomeKeyService](../builds/proskurnin-preview-v1/app/src/local/proskurnin/preview/HomeKeyService.java)

Приватные материалы находятся локально в `reports/home-double-tap-20261209/private/`. Код, APK, версии, настройки и буферы logcat в ходе проверки не менялись.
