# Проверка функций TV API с ops-us

Постоянный адрес для монитора — `https://moskva1147.proskurn.in/tv-api/v1`. Используйте HTTPS с проверкой сертификата, без перенаправлений. Проверено 21 декабря 2026 года.

Для функций используйте профиль `tv-synthetic-monitor`. На ops-us в `~/.config/serverops-fleet/tv-monitor-probe.token` уже лежит ключ без префикса, права 0600. Читайте его без завершающего перевода строки. Заголовок — `Authorization: Bearer <ключ>` с одним пробелом. Существующий `tv-monitor.token` оставьте для `serverops-monitor` и статуса устройств. Там заголовок хранится целиком.

Все семь запросов используют GET без тела. Ожидается HTTP 200 и JSON. У weather и rates проверяйте также `_proskurnin.stale == false`. Ответ с устаревшими данными означает деградацию.

| Путь относительно базы | Минимальная проверка |
|---|---|
| `/health` | `ok == true`, `service == "gateway"` |
| `/weather/open_meteo` | В `current` числа `temperature_2m`, `weather_code`, `time`. Нулевая температура допустима |
| `/weather/wttr` | В `current_condition[0]` поле `temp_C` преобразуется в число |
| `/rates` | `rates.USD`, `rates.EUR`, `rates.CNY` положительны. Без параметров валют и даты |
| `/youtube/channel?interval=1800` | Непустые `channel_id` и `title`, `stale == false`, целое `subscriber_count` либо `hidden == true`. Не отправляйте X-TV-Subscribers |
| `/tmdb/search/movie?query=Matrix&language=ru-RU` | В `results` есть фильм с `id` и непустым `title` |
| `/ai/auth-check` | `ok == true`, `generation == false`. Проверяет авторизацию до relay. Модель не вызывается |

Пример без передачи ключа в аргументах процесса. Не включайте трассировку shell или curl.

```sh
set +x
base=https://moskva1147.proskurn.in/tv-api/v1
printf 'Authorization: Bearer %s\n' "$(cat "$HOME/.config/serverops-fleet/tv-monitor-probe.token")" |
  curl -q --header @- --max-time 25 --fail --silent --show-error "$base/health"
```

Лимит профиля общий для семи маршрутов — 11 запросов за скользящие 30 минут. Планируйте до 10 проверок и один повтор на цикл. AI достаточно проверять каждые 6 часов. При 429 учитывайте Retry-After. При 401 проверьте файл и префикс. При 403 проверьте разрешённые пути и параметры. Не повторяйте 401 и 403. Таймаут или 5xx допускают один повтор. Для штатных проверок не нужны платные POST и доступ к статусу.

Живая проверка с ops-us дала 200 на всех семи путях. Ответы 403 получены для device/status, dream/catalog, network/speed, tmdb/movie/550, rates с параметрами, YouTube с запросом подписок, POST ai/chat, ai/movies, ai/cinema, ai/speech и ai/transcribe. Старый статусный ключ вернул две записи ТВ. Монитор функций и сводка инфраструктуры в этом изменении не переключались.
