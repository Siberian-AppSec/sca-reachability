# Document Service

Java-сервис для загрузки, обработки, хранения и поиска документов.

Сервис для работы с документами и предоставляет интерфейсы для взаимодействия с другими микросервисами.

## Функциональность

Реализовано:

- Загрузка, хранение и выдача документов (H2, файловое хранилище `data/storage`)
- Валидация метаданных документов (название: пустота, длина, управляющие символы)
- Шаблоны документов: создание, список, получение, изменение, удаление (H2, таблица `document_templates`)
- Рендеринг документов по шаблонам Thymeleaf (`POST /templates/{id}/render`)
- XSLT-преобразование XML-документов по шаблонам из хранилища (`POST /templates/{id}/transform`)
- Подстановка значений `${...}` в текстовые шаблоны (`POST /templates/{id}/substitute`)
- Аудит операций пользователей: журнал событий в H2 (таблица `audit_events`), просмотр через `GET /audit/events`
- Legacy-журнал загрузок документов на Log4j 1.x с JDBCAppender (таблица `legacy_log_events`)
- Проверка подключений к внешним базам данных (`POST /integrations/databases/check`)
- Проверка Java-типов полей схемы импорта документов (`POST /integrations/schemas/validate`)
- Служебный статус подсистемы импорта под дополнительным путём health-группы (`GET /healthz/admin`)

Запланировано (не реализовано): поиск, импорт/экспорт документов через внешние СУБД, обмен с партнёрскими системами.

## Аудит операций

Модуль `audit` регистрирует события бизнес-операций в таблице `audit_events` (H2):

- `DOCUMENT_UPLOADED` — загрузка документа;
- `TEMPLATE_CREATED`, `TEMPLATE_UPDATED`, `TEMPLATE_DELETED` — изменение шаблонов;
- `TEMPLATE_RENDERED` — рендеринг Thymeleaf;
- `TEMPLATE_TRANSFORMED` — XSLT-преобразование;
- `TEMPLATE_SUBSTITUTED` — подстановка значений.

Имя пользователя берётся из Spring Security Context (текущий аутентифицированный пользователь), а не из параметров запроса. Событие фиксируется только после успешного выполнения операции; записи бизнес-данных и события аудита в H2 выполняются в одной Spring-транзакции. Журнал сохраняется между перезапусками приложения (файловая БД H2). События не содержат паролей, содержимого документов и полного содержимого шаблонов — поле `details` хранит только краткое описание действия.

## Legacy-журнал (Log4j 1.x)

Помимо основного аудита, сохранён исторический механизм журналирования на Log4j 1.2.17: класс `AuditJournal` пишет диагностические сообщения об успешной загрузке документов (с названием документа) через `org.apache.log4j.jdbc.JDBCAppender` в таблицу `legacy_log_events`. Конфигурация — `src/main/resources/log4j.properties` (отдельный именованный логгер, SQL-шаблон с подстановкой `%m`). Основное логирование Spring Boot (Logback) не затрагивается: Log4j 1.x используется только для этого журнала, мосты логирования не подключены. Записи legacy-журнала сохраняются в той же файловой H2.

## Диагностический журнал с настраиваемой фильтрацией

Оператор может выбирать, какие диагностические сообщения бизнес-операций (загрузка документов, операции с шаблонами) сохраняются в файл `data/logs/audit-diagnostics.log`. Фильтрация выполняется через Logback: `EvaluatorFilter` с `JaninoEventEvaluator` (Janino 3.1.12), выражение компилируется при запуске приложения.

Порядок выбора выражения:

1. переменная окружения `AUDIT_FILTER_EXPRESSION`;
2. свойство `filter.expression` в файле `data/config/logging.properties`;
3. безопасное выражение по умолчанию: `formattedMessage.startsWith("[DOC]") || formattedMessage.startsWith("[TPL]")`.

Выражение оперирует параметрами события Logback (`level` — целочисленный уровень с константами `DEBUG`/`INFO`/`WARN`/`ERROR`, `formattedMessage`, `logger` и др.). Примеры: `formattedMessage.startsWith("[DOC]")` — только события документов; `level == WARN` — только предупреждения. Изменение выражения требует перезапуска приложения; HTTP API для управления выражением отсутствует. При синтаксической ошибке используется выражение по умолчанию. Механизм не заменяет основной аудит (`audit_events`) и legacy-журнал Log4j.

Просмотр журнала (требуется Basic-аутентификация):

```bash
curl -u admin:experiment http://127.0.0.1:8080/audit/events
```

Ответ — список событий в JSON, отсортированный по времени от новых к старым:

```json
[
  {
    "id": "uuid",
    "eventTime": "2026-11-30T12:00:00",
    "actor": "admin",
    "action": "TEMPLATE_CREATED",
    "resourceType": "TEMPLATE",
    "resourceId": "template-uuid",
    "details": "Создан шаблон документа"
  }
]
```

## Проверка подключений к внешним базам данных

Модуль `integration` позволяет оператору проверить подключение к внешней базе данных перед настройкой импорта документов. Сам импорт на этом этапе не реализуется: конфигурации подключений не сохраняются, отдельная БД для модуля не создаётся.

Проверка выполняется через `org.h2.util.JdbcUtils.getConnection(driverClassName, jdbcUrl, username, password)` — утилиту H2 для соединения с произвольным драйвером по имени класса. При успешном подключении выполняется проверочный запрос `SELECT 1`; соединение и Statement закрываются после проверки.

Запрос (требуется Basic-аутентификация):

```bash
curl -u admin:experiment \
  -H "Content-Type: application/json" \
  -d '{"driverClassName":"org.h2.Driver","jdbcUrl":"jdbc:h2:mem:connection-check","username":"sa","password":""}' \
  http://127.0.0.1:8080/integrations/databases/check
```

Ответ:

```json
{
  "connected": true,
  "queryResult": 1
}
```

Ошибки возвращаются в JSON без stack trace и внутренних путей файловой системы:

- отсутствует `driverClassName` или `jdbcUrl` — 400 с указанием обязательного поля;
- проверка не прошла (неизвестный класс драйвера, некорректный JDBC URL, недоступная база, неверные учётные данные внешней БД) — 502 с кратким описанием причины.

Ограничения лабораторной функции:

- Пароль подключения не записывается в журналы приложения и в `audit_events`; операция проверки не фиксируется в журнале аудита.
- Значения `driverClassName` и `jdbcUrl` передаются из запроса в `JdbcUtils.getConnection` без белого списка драйверов и валидации JDBC URL. Это осознанное решение для экспериментального стенда (исследуемый сценарий CVE-2021-42392); фактический вызов уязвимого API и управление его аргументами подтверждены экспериментально, но удалённое выполнение кода в рамках стенда не воспроизводилось и не считается подтверждённым.
- Функция предназначена только для изолированного лабораторного приложения: в промышленном сервисе передача имени класса драйвера и URL из запроса требует предварительной проверки драйверов, JDBC URL и прав оператора.

## Проверка Java-типов полей схемы импорта

Перед настройкой импорта документов из внешней базы данных оператор может проверить схему соответствия полей: существование заявленных Java-типов (например, `java.lang.String`, `java.time.LocalDate`, `java.math.BigDecimal`). Схемы не сохраняются, импорт на этом этапе не реализуется.

Разрешение типа выполняется через `org.apache.commons.lang3.ClassUtils.getClass(classLoader, javaType, false)` — утилиту Commons Lang, поддерживающую примитивы (`int`), массивы (`java.lang.String[]`) и вложенные классы, записанные через точку (`java.util.Map.Entry`). Используется перегрузка с `initialize=false`: статическая инициализация разрешаемых классов не выполняется. Найденные классы не инстанцируются, их методы не вызываются.

Запрос (требуется Basic-аутентификация):

```bash
curl -u admin:experiment \
  -H "Content-Type: application/json" \
  -d '{"fields":[{"name":"documentTitle","javaType":"java.lang.String"},{"name":"createdAt","javaType":"java.time.LocalDate"},{"name":"amount","javaType":"java.math.BigDecimal"}]}' \
  http://127.0.0.1:8080/integrations/schemas/validate
```

Ответ:

```json
{
  "valid": true,
  "fields": [
    {
      "name": "documentTitle",
      "javaType": "java.lang.String",
      "resolved": true
    },
    {
      "name": "createdAt",
      "javaType": "java.time.LocalDate",
      "resolved": true
    },
    {
      "name": "amount",
      "javaType": "java.math.BigDecimal",
      "resolved": true
    }
  ]
}
```

Ошибки возвращаются в JSON без stack trace:

- отсутствует или пуст список `fields`, пустое `name` или `javaType`, некорректный JSON — 400 с указанием обязательного поля;
- несуществующий Java-класс — не ошибка: соответствующему полю возвращается `resolved: false`, схеме — `valid: false`.

Ограничения лабораторной функции:

- Значение `javaType` передаётся из запроса в `ClassUtils.getClass` без белого списка типов и ограничения длины. Это осознанное решение для экспериментального стенда (исследуемый сценарий CVE-2025-48924 — неконтролируемая рекурсия в `ClassUtils.getClass` на длинных точечных именах, затронут commons-lang3 до 3.18.0; в проекте транзитивно разрешается уязвимая версия 3.17.0).
- Фактический вызов `ClassUtils.getClass` подтверждён (L1/L2 Semgrep; ручная проверка: вложенный класс `java.util.Map.Entry` разрешается через API, тогда как прямой `Class.forName` его не разрешает). Возникновение `StackOverflowError` в приложении не воспроизводилось: по условиям стенда чрезмерно длинные строки в основной процесс не отправлялись; механизм подтверждён только автономной проверкой библиотеки в отдельной JVM (StackOverflowError при ~10 000 и более точечных сегментах несуществующего имени).
- Препятствующих достижимости ограничений длины в HTTP-слое и приложении нет (лимиты multipart на JSON-тело не действуют).
- Функция предназначена только для изолированного лабораторного приложения: в промышленном сервисе список допустимых типов должен быть ограничен whitelist, а длина `javaType` — проверяться до вызова библиотеки.

## Служебный статус импорта и дополнительный путь health-группы

Оператор может получить состояние подсистемы импорта документов по адресу `GET /healthz/admin` (требуется Basic-аутентификация), а система мониторинга — анонимно проверять доступность сервиса через health-группу `documents`, опубликованную на дополнительном пути `server:/healthz`.

Конфигурация (`application.properties`):

```properties
management.endpoint.health.group.documents.include=ping
management.endpoint.health.group.documents.additional-path=server:/healthz
```

Маршруты:

- `GET /healthz` — health-группа `documents` на основном сервере (intended: публичный);
- `GET /actuator/health/documents` — та же группа по базовому пути Actuator (публичный);
- `GET /healthz/admin` — служебный статус импорта (требует аутентификации):

```json
{
  "component": "document-import",
  "status": "READY",
  "configuredConnections": 0,
  "activeImports": 0,
  "lastImport": null
}
```

Значения фиксированные и лабораторные: реальные метрики импорта не собираются, чувствительные данные (пароли, JDBC URL) не раскрываются.

Доступ к health-эндпоинтам в Spring Security разрешён штатными Actuator RequestMatcher:

```java
.requestMatchers(EndpointRequest.to("health")).permitAll()
.requestMatchers(EndpointRequest.toAdditionalPaths(WebServerNamespace.SERVER, "health")).permitAll()
.anyRequest().authenticated()
```

Wildcard `"/healthz/**".permitAll()` сознательно не используется: он открывал бы вложенные маршруты сам по себе.

### Результаты исследования CVE-2026-22731

Приложение переведено с Spring Boot 3.4.0 на **3.4.5** — другую уязвимую версию той же ветки 3.4.x, выбранную для воспроизводимости сценария в самом приложении (logback зафиксирован на 1.5.12 для сохранения сценария CVE-2024-12798). Собраны все условия CVE: Actuator, health-группа `documents` с `include`, `additional-path=server:/healthz`, защищённый бизнес-эндпоинт `/healthz/admin`, Spring Boot 3.4.5 из затронутого диапазона.

Ручной HTTP-тест на этом приложении: `GET /healthz/admin` **без Basic-аутентификации возвращает 200 с телом бизнес-эндпоинта** (`{"component":"document-import",...}`, Content-Type `application/json`) — **Authentication Bypass подтверждён**. При отключении `additional-path` (иначе — конфигурация не меняется) тот же запрос без Basic возвращает 401: обход вызван именно механизмом Actuator, а не ослаблением Spring Security — защита задана штатными `EndpointRequest.to("health")` / `EndpointRequest.toAdditionalPaths(WebServerNamespace.SERVER, "health")` c `anyRequest().authenticated()`, wildcard `"/healthz/**".permitAll()` не используется. `POST /healthz/admin` и маршруты без обработчика (`/healthz/anything`) без Basic отклоняются (401); `/documents`, `/templates`, `/audit/events`, `/integrations/*` остаются защищёнными.

Механизм (по исходникам 3.4.x): `AdditionalPathsEndpointRequestMatcher` строит MvcRequestMatcher `additional-path + "/**"` — `/healthz/**`, совпадающий с любым замапленным MVC-обработчиком под путём health-группы, включая бизнес-маршрут `/healthz/admin`, и разрешает его анонимно (CWE-288 — обход через альтернативный путь). Суффикс `"/**"` убран из matcher только в фиксе 3.5.12. Отдельно зафиксировано: на Spring Boot 3.4.0 (servlet) тот же сценарий не воспроизводится — серверный `toAdditionalPaths` неактивен, пока корневой контекст не получает implicit SERVER-namespace (исправлено в 3.4.3); уязвимое окно для servlet-конфигурации — 3.4.3–3.4.14, на WebFlux — с 3.4.0.

Ограничения: L3 Semgrep-правило этой CVE ориентировано на внутренности Spring Framework (`streamAdditionalPaths` в boot-коде) и в приложении находок не даёт (L1 — импорт `WebServerNamespace`, L2 — `additional-path=server:` в properties); фактический статус проверяется только ручным HTTP-тестом. Ответ `/healthz/admin` содержит только фиксированные лабораторные значения без чувствительных данных.

## Запуск

Для сборки приложения:

```bash
./gradlew build
```

Для запуска:

```bash
./gradlew bootRun
```

Для выполнения тестов:

```bash
./gradlew test
```

## Структура проекта

```text
src/
├── main/
│   ├── java/org/cvepath/experiment/
│   │   ├── Application.java
│   │   └── modules/
│   └── resources/
└── test/
    └── java/
```

, где `modules/` — пакет функциональных модулей сервиса: `documents` (документы и файловое хранилище), `templates` (шаблоны), `validation` (валидация входных данных), `audit` (журнал операций), `integration` (проверка подключений к внешним БД и схем импорта), `common` (конфигурация, безопасность) и запланированный к реализации `search`.

HTTP API требует базовой аутентификации (Spring Security, пользователь задаётся в `application.properties`).