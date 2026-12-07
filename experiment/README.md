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
- Реестр импортированных legacy-записей на Hibernate ORM 5.6 (`/integrations/legacy-records`)
- Семантический поиск по каталогу документов с фильтрацией по метаданным (Spring AI `SimpleVectorStore`, `GET /integrations/semantic-search`)
- Приём событий внешнего документооборота по устаревшему TCP-каналу архивной системы (Apache Camel MINA, `127.0.0.1:19073`, статус `GET /integrations/legacy-wire/status`)
- Импорт приватных XMSS-ключей устаревшего механизма подписи архивных документов (Bouncy Castle 1.58, `POST /integrations/xmss/keys/import`)
- Запрос метаданных внешнего архива через устаревший HTTPS-шлюз на BCJSSE с диагностикой TLS-соединения (`POST /integrations/archive-gateway/metadata`, статусы `GET /integrations/archive-gateway/status`)

Запланировано (не реализовано): импорт/экспорт документов через внешние СУБД, обмен с партнёрскими системами.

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

## Реестр импортированных legacy-записей (Hibernate ORM)

Document Service хранит записи из legacy-реестра документов: внешняя система назначает собственные строковые идентификаторы, которые сохраняются без переименования для последующей синхронизации. Оператор может зарегистрировать запись, просмотреть импортированные записи (с фильтром по источнику) и массово удалить записи одного источника.

Персистентность модуля — `org.cvepath.experiment.modules.integration.legacy` — построена на **Hibernate ORM `org.hibernate:hibernate-core-jakarta:5.6.15.Final`** (уязвимая версия CVE-2026-0603, jakarta-вариант для совместимости с Boot 3.4.5). SessionFactory инициализируется вручную, без Spring Data JPA и JPA-автоконфигурации; используется отдельная H2-база `data/legacy-hibernate` (основная `data/documentdb` не затрагивается). Конфигурация:

- `hibernate.hql.bulk_id_strategy = org.hibernate.hql.spi.id.inline.InlineIdsOrClauseBulkIdStrategy` — уязвимая стратегия (активна в созданной SessionFactory, подтверждается логом и формой генерируемого SQL);
- `hbm2ddl.auto=update`, `show_sql=true` — SQL виден в логе приложения.

Сущности: `LegacyDocumentRecord` (строковый `@Id`, `sourceSystem`, `title`, `importedAt`) с `@Inheritance(JOINED)` и подкласс `LegacyDocumentAttachment` (`fileName`, `sizeBytes`). JOINED-иерархия функционально необходима: bulk-операции по сущности, размазанной на несколько таблиц, выполняются через `MultiTableBulkIdStrategy` — именно она порождает SQL уязвимой стратегии.

API (требуется Basic-аутентификация):

```bash
# регистрация записи внешнего реестра (kind: DOCUMENT — по умолчанию, или ATTACHMENT)
curl -u admin:experiment -H "Content-Type: application/json" \
  -d '{"id":"ARCHIVE-2026-001","sourceSystem":"legacy-archive","title":"Договор поставки"}' \
  http://127.0.0.1:8080/integrations/legacy-records

# список записей (опционально ?sourceSystem=...)
curl -u admin:experiment http://127.0.0.1:8080/integrations/legacy-records

# массовое удаление записей источника (HQL bulk delete, параметризованный)
curl -u admin:experiment -X DELETE \
  "http://127.0.0.1:8080/integrations/legacy-records/by-source?sourceSystem=legacy-archive"
```

Массовое удаление выполняется HQL-операцией `delete from LegacyDocumentRecord r where r.sourceSystem = :source` (параметр связан через `setParameter`; ручной SQL-конкатенации нет).

### Результаты исследования CVE-2026-0603

Разграничение уровней доказанности:

1. **Уязвимая версия присутствует**: `hibernate-core-jakarta:5.6.15.Final` (Hibernate 5.6.15.Final в runtimeClasspath, подтверждено dependencyInsight и логом `HHH000412`). Примечание: advisory GHSA-2p5w-cvg5-gc5c и CSAF Red Hat связывают CVE с артефактом `org.hibernate:hibernate-core` (>= 5.2.8), jakarta-вариант в SCA-базах не перечислен — SCA-сопоставление по GAV может пропустить находку, хотя уязвимая реализация (`InlineIdsOrClauseBuilder` с неэкранирующим `quoteIdentifier`) в jakarta-JAR подтверждена по исходникам.
2. **Опасная стратегия активна**: в созданной SessionFactory (лог «активная стратегия bulk_id: …InlineIdsOrClauseBulkIdStrategy»).
3. **Bulk-операция реально достигает механизма Hibernate**: стек вызова ошибки проходит `MultiTableDeleteExecutor → AbstractInlineIdsDeleteHandlerImpl`; сгенерированный SQL имеет OR-clause форму стратегии: `delete from legacy_document_records where (id = 'ARCHIVE-2026-001') or (id = 'ARCHIVE-2026-002')` (SQL построен самой ORM).
4. **Пользовательский ID попадает в хранилище**: INSERT параметризован (`insert … values (?, ?, ?, ?)`), ID с кавычкой сохраняется и читается из БД без изменений (проверено через API).
5. **Сохранённый ID участвует в генерации SQL**: перед bulk-операцией Hibernate выполняет `select id from legacy_document_records where source_system=?` и инлайнит сохранённые значения в DELETE.
6. **SQL-инъекция подтверждена экспериментально (second-order)**:
   - дефект экранирования: ID `LAB-QUOTE-'-MARK` порождает `… where (id = 'LAB-QUOTE-'-MARK')` — кавычка не экранирована, H2 отвергает запрос (SQLGrammarException, 500);
   - воздействие (bounded, изолированная БД, состояние сохранено): ID `LAB') or ('a'='a` порождает `… where (id = 'LAB') or ('a'='a')` — всегда-истинный предикат; удаление источника из одной записи ответило `deleted:1`, но уничтожило **все** записи обеих таблиц, включая контрольные из других источников. Демонстрация выполнена на безвредных контрольных записях в изолированной legacy-БД, исходное состояние восстановлено.

Semgrep (правила не изменялись): L2 — 2 находки (`l2-builder-usage`: строковый литерал стратегии в `LegacyHibernateBootstrap`; `l2-jpa-string-id-with-joined-inheritance`: строковый `@Id` + JOINED); L1 — 0 (импортов InlineIds* в приложении нет, конфигурация программная — не в properties/xml); L3 — 0: sink (`new InlineIdsOrClauseBuilder`) находится внутри зависимости, поток проходит через БД, HTTP-источник и sink не встречаются ни в одном методе — классы причин зафиксированы; `l2-jpa-bulk-modifying-query` пропускает параметризованный вызов: обязательный `setParameter` разрывает цепочку `createQuery($Q).executeUpdate()` (подтверждено пробником: без параметра — срабатывает).

Ограничения: jakarta.persistence-api 3.1.0 и byte-buddy 1.15.11 подняты BOM Boot поверх 3.0.0/1.12.18 из POM Hibernate — совместимость подтверждена рантаймом; уязвимость демонстрировалась только в изолированной lab-БД; SCA-разрыв для jakarta-артефакта зафиксирован выше.

## Семантический поиск по каталогу документов (Spring AI SimpleVectorStore)

Document Service предоставляет сотрудникам поиск по проиндексированным описаниям документов: указывается поисковый запрос и поле метаданных (например, `category`, `department`, `language`, `sourceSystem`), по которому необходимо отфильтровать результаты. Поиск выполняется по смысловой близости текста запроса и описаний документов, фильтрация — по точному совпадению значения выбранного поля метаданных.

### Архитектура

Модуль `org.cvepath.experiment.modules.integration.search` разделён на HTTP-слой, бизнес-логику и интеграцию со Spring AI:

```text
SemanticSearchController (HTTP, валидация параметров)
    → DocumentSemanticSearchService (бизнес-логика, сборка фильтра)
        → SimpleVectorStore (Spring AI, similaritySearch + вычисление фильтра)
```

- `SemanticSearchConfig` — создаёт `DeterministicHashEmbeddingModel` и `SimpleVectorStore` через штатный builder выбранной версии: `SimpleVectorStore.builder(embeddingModel).build()`.
- `DocumentCatalogIndex` — наполняет хранилище демонстрационными документами через реальный API `SimpleVectorStore.add(...)`.
- `DocumentSemanticSearchService` — строит фильтр средствами библиотеки (`FilterExpressionBuilder.eq(filterKey, filterValue).build()` → `Filter.Expression`) и выполняет `SimpleVectorStore.similaritySearch(SearchRequest.builder()...filterExpression(filter).build())`.

### Зависимость

Подключён единственный артефакт Spring AI (не starter, без LLM SDK):

```groovy
implementation 'org.springframework.ai:spring-ai-vector-store:1.0.4'
```

Разрешение (Gradle, BOM Spring Boot 3.4.5 не менялся):

- `org.springframework.ai:spring-ai-vector-store:1.0.4` → `spring-ai-model:1.0.4` → `spring-ai-commons:1.0.4`, `spring-ai-template-st:1.0.4`;
- транзитивные версии приводятся BOM Boot к уже используемым в проекте: micrometer-observation 1.15.9 → 1.14.6, reactor-core 3.7.16 → 3.7.5, spring-messaging 6.2.16 → 6.2.6, jackson-databind → 2.18.3, spring-expression 6.2.6 — конфликтов на рантайме не выявлено;
- зафиксированные версии не изменены: Logback 1.5.12, Hibernate ORM jakarta 5.6.15.Final, H2 2.0.204, commons-lang3 3.17.0.

### Локальная детерминированная модель эмбеддингов

`SimpleVectorStore` требует `EmbeddingModel`. Для лабораторного стенда реализован `DeterministicHashEmbeddingModel` — детерминированная хэш-модель без внешних вызовов (не языковая модель):

- контракт Spring AI 1.0.4: реализованы абстрактные `call(EmbeddingRequest)` и `embed(Document)`, переопределён `dimensions()`; default-методы `embed(String)`/`embed(List<String>)` библиотеки цепочкой приводят к `call`;
- вектор фиксированной размерности 128: меш токенов (веса 1.0) и символьных триграмм (0.5), индекс buckets — FNV-1a 64 по нормализованному тексту, итог L2-нормализован;
- нет сетевых запросов, API-ключей, загрузки моделей и GPU; эмбеддинги стабильны между запусками (проверено повторным стартом: идентичные similarity score), одинаковы по размерности, ненулевые по норме.

Модель предназначена для лабораторного поиска; качество семантической близости не является предметом эксперимента.

### Исходные данные индекса

Демонстрационный индекс в памяти (6 документов, `org.springframework.ai.document.Document` с фиксированными ID, добавлены через `vectorStore.add(...)` при старте; в логе видны строки `Calling EmbeddingModel for document id = ...` самой библиотеки):

| ID | Документ | category | department | language | sourceSystem |
|---|---|---|---|---|---|
| doc-contract-001 | Договор поставки промышленного оборудования | contract | legal | ru | archive |
| doc-contract-002 | Договор поставки канцелярских товаров | contract | procurement | ru | crm |
| doc-act-001 | Акт выполненных работ | act | operations | ru | archive |
| doc-invoice-001 | Счёт на оплату услуг связи | invoice | finance | ru | erp |
| doc-regulation-001 | Внутренний регламент документооборота | regulation | legal | ru | archive |
| doc-manual-001 | Техническая инструкция по эксплуатации сервера | manual | it | en | confluence |

Отдельная БД не используется; существующая H2 не затрагивается.

### API

`GET /integrations/semantic-search` — параметры `query` (текст запроса), `filterKey` (поле метаданных), `filterValue` (ожидаемое значение). Все параметры обязательны; пустые — HTTP 400. Эндпоинт защищён HTTP Basic, как и остальные `/integrations/*`.

```bash
curl -u admin:experiment -G \
  'http://127.0.0.1:8080/integrations/semantic-search' \
  --data-urlencode 'query=договор поставки' \
  --data-urlencode 'filterKey=category' \
  --data-urlencode 'filterValue=contract'
```

Ответ — список документов с ID, текстом, метаданными и similarity score (поле `distance` в метаданных добавляет сам SimpleVectorStore):

```json
[
  {
    "documentId": "doc-contract-001",
    "text": "Договор поставки промышленного оборудования...",
    "metadata": {"category": "contract", "department": "legal", "language": "ru", "sourceSystem": "archive", "distance": 0.55},
    "score": 0.45
  }
]
```

Ограничения лабораторной функции: `filterKey` передаётся из HTTP-запроса в фильтр векторного хранилища без белого списка полей и валидации символов. Это осознанное решение для экспериментального стенда (исследуемый сценарий CVE-2026-22738); в промышленном сервисе поле метаданных должно ограничиваться whitelist и экранироваться до передачи в хранилище, либо использоваться исправленная версия Spring AI (1.0.5+).

### Результаты исследования CVE-2026-22738

CVE-2026-22738 (CVSS 9.8, Critical, опубликована 26–27 марта 2026): SpEL Injection через неэкранированный ключ фильтра в `SimpleVectorStore`. Затронуты Spring AI 1.0.0–1.0.4 и 1.1.0–1.1.3; исправления — 1.0.5 и 1.1.4.

Механизм (проверен по исходникам и байткоду артефакта 1.0.4 из Maven Central): `SimpleVectorStore.doFilterPredicate()` создаёт `StandardEvaluationContext`, кладёт туда `#metadata` и вычисляет `expressionParser.parseExpression(filterExpressionConverter.convertExpression(filter)).getValue(context, Boolean.class)`. В `SimpleVectorStoreFilterExpressionConverter.doKey()` идентификатор ключа вставляется в SpEL-строку без экранирования:

```java
context.append("#metadata['").append(identifier).append("']");
```

Значения фильтра в 1.0.4 экранируются (`emitSpelString`), ключ — нет: инъекция выполняется именно через `filterKey`, а не через `filterValue`.

Разграничение уровней доказанности:

1. **Уязвимая зависимость присутствует**: `org.springframework.ai:spring-ai-vector-store:1.0.4` (resolved, dependencyInsight; версия в затронутом диапазоне 1.0.0–1.0.4).
2. **Используется SimpleVectorStore**: хранилище создано через builder, наполнено 6 документами (лог `Calling EmbeddingModel for document id = ...`), поиск и фильтрация реально выполняются.
3. **Пользователь контролирует filterKey**: HTTP-параметр `filterKey` из `GET /integrations/semantic-search` без валидации передаётся в `FilterExpressionBuilder.eq(filterKey, filterValue)` и далее в `SearchRequest.filterExpression(...)`.
4. **Фильтр действительно преобразуется в SpEL**: подтверждено stack trace при синтаксически неверном ключе `category'] == 'x' and ((` — `SpelParseException` с телом сконвертированного выражения `#metadata['category'] == 'x' and (('] == 'contract'`, трасса проходит `DocumentSemanticSearchService.search → AbstractObservationVectorStore.similaritySearch → SimpleVectorStore.doSimilaritySearch:139 → lambda$doFilterPredicate$2:147 → SpelExpressionParser.doParseExpression` (Spring Expression 6.2.6). Значит, `SimpleVectorStoreFilterExpressionConverter` и `SpelExpressionParser` реально достигаются внутри библиотеки; при корректных выражениях вычисление идёт через `StandardEvaluationContext` (`getValue(context, Boolean.class)`).
5. **Изменение логики выражения подтверждено** (безвредные тесты, только localhost, без команд/файлов/сети):
   - контроль `filterKey=category&filterValue=nonexistent` → 0 документов (`#metadata['category'] == 'nonexistent'`);
   - инъекция `filterKey=category'] == 'nonexistent' or 'a' == 'a' or #metadata['b` при том же `filterValue` → **6 документов**: итоговое SpEL `#metadata['category'] == 'nonexistent' or 'a' == 'a' or #metadata['b'] == 'nonexistent'` — всегда-истинный предикат, составленный из недоверенного ключа;
   - инъекция `filterKey=category'] == 'zzz' or #metadata['department&filterValue=legal` → **2 документа** с `department=legal` (контроль с тем же значением — 0): недоверенный ключ перенаправил предикат на другое поле, что доказывает фактическое вычисление переменной `#metadata` в `StandardEvaluationContext`.
   Зафиксирована SpEL Injection на уровне вычисления выражения.
6. **RCE не подтверждён и не проверялся**: dangerous-примитивы (выполнение команд, чтение файлов, обращение к сети) в рамках стенда не выполнялись; подтверждение инъекции логики выражения не эквивалентно доказанному RCE, несмотря на CVSS 9.8.

Базовые сценарии (все с Basic): поиск `category=contract` → 2 документа; `department=legal` → 2; `language=ru` → 5; `category=invoice` → 1 (исключение остальных); несуществующий ключ метаданных → 0; пустые параметры → 400; без Basic → 401. Устойчивость эмбеддингов между перезапусками проверена (идентичные score).

### Semgrep L0–L3

Semgrep 1.160.0, `cve-2026-22738.yaml`, `semgrep --validate` — 0 ошибок, 6 правил (5 исходных + добавленное audit-L3 `spring-ai-spel-l3-tainted-filter-key`, см. readme CVE); скан `experiment/src/main/java` + `resources` — 72 файла, 7 находок.

- **L0** (зависимость): `spring-ai-vector-store:1.0.4` в build.gradle и resolved graph, версия в affected range — условие CVE выполнено.
- **L1** — 6 находок: импорты `SimpleVectorStore`/`SearchRequest` и объявления полей `SimpleVectorStore $STORE` в `DocumentCatalogIndex.java:11,19`, `SemanticSearchConfig.java:5`, `DocumentSemanticSearchService.java:7,8,18`.
- **L2** (`l2-similarity-search-filter`) — 1 находка: `DocumentSemanticSearchService.java:30` — `vectorStore.similaritySearch(SearchRequest.builder()...filterExpression(filter).build())`. Шаблон правила совпадает с фактическим API Spring AI 1.0.4 (builder-цепочка `SearchRequest.builder().query().filterExpression().build()`); упомянутый в описании CVE старый API `withFilterExpression(...)` в 1.0.4 отсутствует.
- **L2** (`l2-spel-standard-context`) — 0 находок: правило детектирует прямую сборку SpEL в коде приложения; в стенде `SpelExpressionParser`/`StandardEvaluationContext` используются только внутри библиотеки (что подтверждено stack trace).
- **L3 исходные** — 0 находок, **подтверждённый FN**: правила покрывают только прямые intra-procedural потоки (`@RequestParam`-параметр непосредственно в `filterExpression($PARAM)`/`parseExpression($PARAM)` внутри аннотированного метода, либо `HttpServletRequest.getParameter` в том же методе). Реальный поток проходит через границу классов (Controller → Service) и через `FilterExpressionBuilder.eq(filterKey, filterValue)` → `Filter.Expression` (объект, а не строка-параметр), поэтому metavariable `$PARAM` и `pattern-inside` по аннотированному методу не совпадают. Динамически уязвимый путь подтверждён (п. 4–5 выше) — FN зафиксирован, замена `FilterExpressionBuilder` на прямой `parseExpression` ради детекта не выполнялась.
- **L3 audit** (`spring-ai-spel-l3-tainted-filter-key`, taint) — 0 находок: контроллер принимает `filterKey` как `@RequestParam` (источник), но sink (`builder.eq(...)`) находится в сервисном методе без аннотированных параметров; Semgrep CE не связывает межметодный/межфайловый поток, а имя параметра сервисного метода не объявляется HTTP-источником. Правило детектирует прямые потоки HTTP → `FilterExpressionBuilder`/`Filter.Key` в одном методе (подтверждено тест-сниппетами CVE), на многослойном приложении — FN.
- **FP**: среди 7 находок на приложении ложных срабатываний нет — все указывают на код реального уязвимого пути. Отмеченный в readme правила риск FP L2 на захардкоженном фильтре здесь не реализовался (фильтр пользовательский).

## Устаревший TCP-канал обмена метаданными (Apache Camel MINA)

Document Service принимает сообщения от внутренней архивной системы по TCP через компонент Apache Camel MINA. Устаревший протокол передаёт каждое событие внешнего документооборота (например, регистрацию записи в архиве) как Java-сериализованный объект; лабораторный формат — сериализованный String вида `ARCHIVE_EVENT:DOCUMENT_REGISTERED:DOC-001`. Это исследуемый legacy-механизм, а не рекомендуемый способ построения новых интеграций.

### Зависимость

```groovy
implementation platform('org.apache.camel:camel-bom:4.10.7')
implementation 'org.apache.camel:camel-core'
implementation 'org.apache.camel:camel-mina'
```

- Точный GAV: **`org.apache.camel:camel-mina:4.10.7`** (транзитивно `org.apache.mina:mina-core:2.2.4`, `camel-util-json:4.10.7`).
- Версия 4.10.7 входит в затронутый диапазон CVE-2026-40473 (3.0.0 — до 4.14.6); исправления — 4.14.6 / 4.18.2 / 4.20.0.
- `camel-spring-boot-starter` не используется: обычный `DefaultCamelContext` встроен в жизненный цикл Spring Boot через bean-методы `initMethod = "start"` / `destroyMethod = "stop"` в `LegacyMinaConfiguration`.
- Разрешение runtimeClasspath: версии ранее зафиксированных зависимостей не изменились (Logback 1.5.12, H2 2.0.204, Hibernate jakarta 5.6.15.Final, spring-ai-vector-store 1.0.4, commons-lang3 3.17.0, commons-text 1.9, log4j 1.2.17, janino 3.1.12). Camel привнёс только новые артефакты `org.apache.camel:*` (все 4.10.7), `mina-core 2.2.4` и аддитивные `commons-codec 1.17.2`, `victools/jsonschema-generator 4.37.0`, `jaxb-runtime 4.0.5` и др.; конфликтов разрешено два, оба в пользу уже используемых версий: `jackson-dataformat-yaml 2.18.4 → 2.18.3` (правило BOM Boot) и `commons-codec 1.18.0 → 1.17.2` (правило BOM Boot).

### Архитектура

Модуль `org.cvepath.experiment.modules.integration.mina`:

```text
внутренняя архивная система (TCP client)
→ Camel MINA consumer (MinaConsumer, NioSocketAcceptor, 127.0.0.1:19073)
→ LegacyMinaFrameCodecFactory (только фреймирование байтов, без десериализации)
→ IoBuffer (тело сообщения маршрута)
→ Camel TypeConverter: Exchange.getIn().getBody(ObjectInput.class)
→ MinaConverter.toObjectInput(IoBuffer)  ← уязвимый код CVE-2026-40473
→ ObjectInputStream (без ObjectInputFilter)
→ ObjectInput.readObject()
→ LegacyMinaMessageService (проверка типа/формата после readObject, счётчик, lastEventId)
→ GET /integrations/legacy-wire/status (наблюдение, Basic)
```

- `config/LegacyMinaConfiguration` — Spring-конфигурация: `SimpleRegistry` c bean-ом codec `legacyMinaFrameCodec`, `DefaultCamelContext` (имя `legacy-mina-wire`), запуск/остановка вместе со Spring Boot.
- `route/LegacyMinaRoute` — `RouteBuilder`: endpoint + processor (проверка типа тела, преобразование через TypeConverter, `readObject()`, делегирование сервису).
- `codec/LegacyMinaFrameCodecFactory` — транспортный codec фреймирования.
- `service/LegacyMinaMessageService` — обработка события, состояние в памяти.
- `api/LegacyMinaStatusController` + DTO — HTTP-статус канала.

URI endpoint-а (только loopback, отдельный порт лабораторного канала):

```text
mina:tcp://127.0.0.1:19073?sync=false&allowDefaultCodec=false&codec=#legacyMinaFrameCodec
```

### Фреймирование и отключение default codec

У Camel MINA по умолчанию включён `ObjectSerializationCodecFactory` (параметр `allowDefaultCodec`): он десериализует Java-объекты **ещё до маршрута**, на транспортном уровне. Такой путь — десериализация средствами Apache MINA — не является сценарием CVE-2026-40473, поэтому `allowDefaultCodec=false`.

Кастомный codec `legacyMinaFrameCodec` выполняет только фреймирование байтов:

- кадр = 4-байтовый big-endian префикс длины полезной нагрузки + полезная нагрузка (лимит 1 МиБ);
- декодер (на базе `CumulativeProtocolDecoder`) накапливает TCP-фрагменты, выделяет полные кадры и передаёт полезную нагрузку в маршрут как `IoBuffer` — без создания `ObjectInputStream`, `readObject()` и любой интерпретации байтов;
- кодер собирает исходящие сообщения в такой же кадр; поддерживает только байтовые типы (`byte[]`, `IoBuffer`).

Необходимость фреймирования подтверждена экспериментом (временная конфигурация `sync=false&allowDefaultCodec=false` без codec): одиночная малая запись приходила одним `IoBuffer`, но запись сериализованных байтов, разбитая на две части с паузой, порождала в маршруте частичный кадр (24 из 49 байт) и `EOFException` в `readObject()` — TCP не сохраняет границы сообщений. Codec делает границы детерминированными, сохраняя тело сообщения как необработанный `IoBuffer`.

### MinaConverter (уязвимый механизм)

Исходник `org.apache.camel.component.mina.MinaConverter` из `camel-mina-4.10.7.jar` (MinaConverter.java:59-62):

```java
@Converter
public static ObjectInput toObjectInput(IoBuffer buffer) throws IOException {
    InputStream is = toInputStream(buffer);   // buffer.asInputStream()
    return new ObjectInputStream(is);         // без ObjectInputFilter
}
```

Конвертер регистрируется `MinaConverterLoader` (SPI `META-INF/services/org/apache/camel/TypeConverterLoader`) в реестре Camel как пара типов (IoBuffer → ObjectInput). Маршрут вызывает `Exchange.getIn().getBody(ObjectInput.class)` — преобразование выполняет именно этот конвертер из встроенного JAR компонента, после чего маршрут вызывает `readObject()`. Приложение не создаёт `ObjectInputStream` вручную и не копирует `MinaConverter`.

### Отправка безопасного сериализованного сообщения

Локальный клиент (вне проекта, только для ручной проверки):

```java
ByteArrayOutputStream payload = new ByteArrayOutputStream();
try (ObjectOutputStream objects = new ObjectOutputStream(payload)) {
    objects.writeObject("ARCHIVE_EVENT:DOCUMENT_REGISTERED:DOC-001");
}
try (Socket socket = new Socket("127.0.0.1", 19073)) {
    DataOutputStream out = new DataOutputStream(socket.getOutputStream());
    out.writeInt(payload.size());   // префикс длины кадра
    out.write(payload.toByteArray());
    out.flush();
}
```

### HTTP endpoint статуса

`GET /integrations/legacy-wire/status` — только наблюдение, сырые сериализованные данные не возвращаются; защищён HTTP Basic как остальные `/integrations/*` (без Basic — 401, SecurityConfig не менялся, permitAll не добавлялся):

```bash
curl -u admin:experiment http://127.0.0.1:8080/integrations/legacy-wire/status
```

```json
{
  "component": "camel-mina-legacy-wire",
  "listeningAddress": "127.0.0.1",
  "port": 19073,
  "receivedMessages": 3,
  "failedMessages": 1,
  "lastEventId": "DOC-003",
  "lastError": null
}
```

HTTP Basic защищает только HTTP endpoint. TCP listener Camel MINA не имеет аутентификации протокола: он доступен лишь на 127.0.0.1 (loopback), что является лабораторным ограничением, а не защитой.

### Результаты исследования CVE-2026-40473

CVE-2026-40473 (CAMEL-23319, CWE-502): `MinaConverter.toObjectInput(IoBuffer)` создаёт `ObjectInputStream` из сетевых данных без `ObjectInputFilter`. Затронуты camel-mina 3.0.0–4.14.6 / 4.15.0–4.18.2 / 4.19.0–4.20.0.

Разграничение уровней доказанности:

1. **Уязвимая зависимость присутствует**: `org.apache.camel:camel-mina:4.10.7` в resolved runtimeClasspath (`./gradlew dependencies --configuration runtimeClasspath`), версия в затронутом диапазоне; `Apache Camel 4.10.7 (legacy-mina-wire) is starting` в логе.
2. **MINA consumer действительно принимает сетевые данные**: TCP listener привязан — `MinaConsumer: Bound to server address: /127.0.0.1:19073`; соединение и данные приходят от локального TCP-клиента (`ss -ltn`: LISTEN 127.0.0.1:19073).
3. **Данные попадают в IoBuffer**: лог маршрута `Тело сообщения: IoBuffer (класс org.apache.mina.core.buffer.SimpleBufferAllocator$SimpleBuffer), remaining=48 байт, position=0` — в маршрут попадает необработанный IoBuffer, а не десериализованный объект (с default codec тело было бы уже готовым объектом — этот путь отключён `allowDefaultCodec=false`).
4. **Выполняется MinaConverter.toObjectInput()** — два независимых доказательства:
   - jdb (JDWP, `stop in org.apache.camel.component.mina.MinaConverter.toObjectInput`): срабатывание breakpoint-а на потоке MINA; стек: `MinaConverter.toObjectInput ← MinaConverterLoader.lambda ← SimpleTypeConverter.convertTo ← CoreTypeConverterRegistry.convertTo ← MessageSupport.getBody ← LegacyMinaRoute ← CamelInternalProcessor/Pipeline ← MinaConsumer$ReceiveHandler.messageReceived ← MINA filter chain ← executor` — от сетевого потока до уязвимого метода;
   - исключение при некорректной полезной нагрузке: `TypeConversionException ... caused by java.io.StreamCorruptedException` со кадром `at org.apache.camel.component.mina.MinaConverter.toObjectInput(MinaConverter.java:62) ~[camel-mina-4.10.7.jar:4.10.7]` — конвертер вызывается реестром Camel при `getBody(ObjectInput.class)`.
5. **Выполняется ObjectInputStream.readObject()**: jdb `stop in java.io.ObjectInputStream.readObject()` — срабатывание сразу после возврата конвертера, стек `ObjectInputStream.readObject ← LegacyMinaRoute.deserializeAndHandle ← ... ← MinaConsumer$ReceiveHandler.messageReceived`; успешная десериализация подтверждается логом `readObject() вернул java.lang.String` и обработанным событием (`DOC-001`).
6. **Фильтрация классов отсутствует**: в логе `ObjectInputFilter: instance=null, global (jdk.serialFilter)=null`; в jdb на фактическом экземпляре потока `this.getObjectInputFilter() = null`. Глобальный JVM-фильтр в стенде не задан (и ради эксперимента не отключался).
7. **Небезопасная десериализация подтверждена**: сетевые байты из реального TCP-соединения достигают `new ObjectInputStream(...)` внутри уязвимого конвертера и десериализуются через `readObject()` без фильтрации; проверка типа/формата события в сервисе выполняется уже после `readObject()` и не устраняет первопричину.
8. **RCE не подтверждался**: в рамках стенда отправлялись только безопасные payload — сериализованный `java.lang.String` и кадр с некорректными байтами; gadget-классы, ysoserial, payload с командами/файлами/сетью не использовались. Достижение `readObject()` подтверждено, произвольное выполнение кода не проверялось.

Динамическая проверка (все пункты):

1. TCP listener запускается (лог + `ss -ltn`, только 127.0.0.1).
2. Сериализованный String принимается (событие обработано).
3. Сырой body — `IoBuffer` (п. 3 выше).
4. Camel TypeConverter вызывается (`TypeConverterRegistry: конвертер IoBuffer -> ObjectInput: SimpleTypeConverter`; `getBody(ObjectInput.class)`).
5. `MinaConverter.toObjectInput()` выполняется (jdb + stack trace исключения).
6. `ObjectInput.readObject()` выполняется (jdb + результат).
7. Событие обрабатывается (счётчик, lastEventId).
8. HTTP status растёт (`receivedMessages` 0→3 в серии тестов).
9. Некорректные данные (мусорная полезная нагрузка кадра, битый кадр/фрагментация) обрабатываются без падения сервиса: ошибки фиксируются (`failedMessages`, `lastError`), соединение закрывается, приложение продолжает работать.
10. Порт освобождается при остановке: shutdown hook → `CamelContext stop` → `MinaConsumer: Unbinding from server address: /127.0.0.1:19073` → `ss -ltn` подтверждает освобождение.

Семантика InOut endpoint-а: после обработки consumer возвращает отправителю эхо-кадр с исходной полезной нагрузкой (ответ маршрута — `byte[]`, кодируемый фреймирующим codec-ом; MINA `ProtocolCodecFilter` пропускает `IoBuffer` без кодирования — поэтому ответ формируется как `byte[]`).

### Semgrep L0–L3

Semgrep 1.160.0, `cve-2026-40473/cve-2026-40473.yaml` (правила не изменялись), `semgrep --validate` — 0 ошибок, 3 правила; скан `experiment/src/main/java` + `resources` — 81 файл, **2 находки**.

- **L0** (зависимость): `org.apache.camel:camel-mina:4.10.7` в build.gradle и resolved graph, версия в affected range — условие CVE выполнено.
- **L1** (`CVE-2026-40473-L1-import`) — 2 находки: `import org.apache.mina.core.buffer.IoBuffer` в `LegacyMinaFrameCodecFactory.java:13` и `LegacyMinaRoute.java:10`. Оба TP: код работает с реальными IoBuffer из camel-mina. Второй шаблон L1 (`import org.apache.camel.component.mina.MinaConsumer`) — 0 находок: приложение не импортирует MinaConsumer (route строится через RouteBuilder) — ожидаемое ограничение правила.
- **L2** (`CVE-2026-40473-L2-methods`) — 0 находок: правило ищет прямой вызов `MinaConverter.toObjectInput($BUFFER)`, в приложении конвертер вызывается неявно через Camel TypeConverter (`getBody(ObjectInput.class)` → реестр конвертеров). **Подтверждённый FN**: динамическая проверка доказывает фактический вызов (jdb, stack trace). Прямой вызов не добавлялся ради Semgrep.
- **L3** (`CVE-2026-40473-L3-unsafe-deserialization`) — 0 находок: правило ожидает явно видимую intra-procedural цепочку `ObjectInputStream $OIS = MinaConverter.toObjectInput($BUFFER); ... $OIS.readObject()` внутри методов-обработчиков MINA; реальный поток проходит через Camel API (реестр конвертеров, границу методов и классов). **Подтверждённый FN**: уязвимый путь подтверждён динамически, код приложения не менялся ради детекта.
- **FP**: не выявлены (обе L1-находки указывают на код реального уязвимого пути).

### Ограничения эксперимента

- TCP listener без аутентификации протокола доступен только на loopback (127.0.0.1) — лабораторное ограничение; в реальном развертывании экспозиция MINA-порта недоверенным сетям при уязвимой версии camel-mina означает достижимость CVE без аутентификации.
- Состояние канала (счётчики, lastEventId) хранится в памяти и сбрасывается при перезапуске; в основную БД ничего не записывается.
- Отправка некорректных данных закрывает TCP-сессию (ошибка фреймирования/десериализации), приложение продолжает работать; повторные соединения обрабатываются.
- Демонстрировались только безвредные payload (String, мусорные байты); RCE не проверялся (см. п. 8).
- L2/L3 Semgrep-правила фиксируют только прямые вызовы — для данного сценария достижимости (вызов конвертера через Camel TypeConverter) статический анализ уровня L2/L3 даёт FN; фактический путь подтверждается динамической проверкой.

## Импорт приватных XMSS-ключей (Bouncy Castle 1.58)

Document Service импортирует приватные XMSS-ключи, использовавшиеся устаревшим механизмом подписи архивных документов: ключи выгружаются из внешней системы архивного хранения и передаются в Base64 для проверки и регистрации в сервисе. Секретный материал ключа в ответе не раскрывается и не сохраняется.

### Зависимость

```groovy
implementation 'org.bouncycastle:bcprov-jdk15on:1.58'
```

- Точный GAV: **`org.bouncycastle:bcprov-jdk15on:1.58`** (единственный артефакт Bouncy Castle в проекте, транзитивных зависимостей не имеет).
- Версия 1.58 входит в затронутый диапазон CVE-2018-1000613 (1.58 включительно, до 1.60); исправление — 1.60 (коммит bc-java `4092ede58da51af9a21e4825fbad0d9a3ef5a223`).
- Разрешение runtimeClasspath: версии ранее зафиксированных библиотек не изменились (Logback 1.5.12, H2 2.0.204, Hibernate jakarta 5.6.15.Final, spring-ai-vector-store 1.0.4, commons-lang3 3.17.0, commons-text 1.9, log4j 1.2.17, janino 3.1.12, camel-mina 4.10.7, mina-core 2.2.4); bcprov добавлен без конфликтов (`dependencyInsight`: единственная запись `org.bouncycastle:bcprov-jdk15on:1.58`).
- Совместимость с Java 17: артефакт скомпилирован для JDK 1.5+, классы XMSS не используют недоступные на 17 API (проверено компиляцией, запуском приложения и восстановлением ключа под JDK 17.0.21).

### Архитектура

Модуль `org.cvepath.experiment.modules.integration.xmss`:

```text
HTTP POST /integrations/xmss/keys/import (Basic-аутентификация)
→ XmssKeyImportController (HTTP, валидация наличия поля)
→ XmssKeyImportService (Base64-декодирование, проверка размера входных данных,
                        параметры legacy-механизма: XMSS, высота 10, SHA-256)
→ XMSSPrivateKeyParameters.Builder(params).withPrivateKey(byte[], params).build()   ← реальный API Bouncy Castle 1.58
→ XMSSPrivateKeyParameters.<init>: разбор заголовка (index, seeds, root)
→ XMSSUtil.deserialize(bdsStateBinary)   ← уязвимый код CVE-2018-1000613 (внутри библиотеки)
→ new ObjectInputStream(...) → readObject()   ← без ObjectInputFilter и проверки класса
→ (BDS) приведение типа после десериализации
→ результат импорта без секретного материала (сводка: схема, высота, хэш, индекс, остаток подписей, размер)
```

- `api/XmssKeyImportController` — HTTP-слой (`/integrations/xmss/keys/import`), защищён HTTP Basic как остальные `/integrations/*` (без Basic — 401, SecurityConfig не менялся).
- `api/dto/XmssKeyImportRequest`, `api/dto/XmssKeyImportResponse` — запрос (ключ в Base64) и ответ (только открытые параметры ключа).
- `service/XmssKeyImportService` — бизнес-логика: Base64-декодирование, проверка размера (минимум 133 байта — заголовок 132 + непустое BDS-состояние; максимум 64 КиБ декодированных данных), передача байтов в штатный API восстановления ключа BC 1.58.
- `domain/XmssKeyImportException` — ошибка восстановления ключа → HTTP 422 (обработчик добавлен в `GlobalExceptionHandler`).

Приложение не создаёт `ObjectInputStream` и не вызывает `readObject()`: Java-десериализация выполняется целиком внутри библиотеки Bouncy Castle 1.58 (см. ниже).

### Уязвимый механизм (по исходникам 1.58 и коммиту исправления)

Путь восстановления приватного ключа из байтов в 1.58 — `XMSSPrivateKeyParameters.Builder.withPrivateKey(privateKey, params).build()` (метода `fromByteArray` в 1.58 **нет**; аналогичный путь есть у `XMSSMTPrivateKeyParameters.Builder` для XMSS^MT через `BDSStateMap`). Конструктор разбирает заголовок (`index || secretKeySeed || secretKeyPRF || publicSeed || root`), извлекает остаток байтов как сериализованное BDS-состояние и восстанавливает его:

```java
// org.bouncycastle.pqc.crypto.xmss.XMSSPrivateKeyParameters (1.58), строки 88-108
byte[] bdsStateBinary = XMSSUtil.extractBytesAtOffset(privateKey, position, privateKey.length - position);
BDS bdsImport = null;
try {
    bdsImport = (BDS)XMSSUtil.deserialize(bdsStateBinary);
} catch (IOException e) { e.printStackTrace(); }        // ошибка печатается и глотается
catch (ClassNotFoundException e) { e.printStackTrace(); }
bdsImport.setXMSS(builder.xmss);                        // NPE при неудачной десериализации
```

```java
// org.bouncycastle.pqc.crypto.xmss.XMSSUtil (1.58), строки 325-331
public static Object deserialize(byte[] data) throws IOException, ClassNotFoundException {
    ByteArrayInputStream in = new ByteArrayInputStream(data);
    ObjectInputStream is = new ObjectInputStream(in);
    return is.readObject();                             // без ObjectInputFilter, без проверки класса
}
```

Сериализованное BDS-состояние — это Java-сериализованный объект: `readObject()` инстанцирует класс, выбранный байтами входного ключа, ещё до приведения к `BDS` (CWE-470: класс из недоверенных данных выбирается без валидации). Исправление в 1.60 (коммит `4092ede`) добавило в `deserialize(byte[], Class)` проверку `clazz.isInstance(obj)` и остатка потока, а ошибки импорта — `IllegalArgumentException` вместо `printStackTrace`/NPE.

### API

`POST /integrations/xmss/keys/import` — тело `{"keyBase64": "<приватный XMSS-ключ в Base64>"}`. Требуется Basic-аутентификация. Ответ содержит статус и открытые параметры ключа:

```bash
curl -u admin:experiment -H "Content-Type: application/json" \
  -d @valid-key.json http://127.0.0.1:8080/integrations/xmss/keys/import
```

```json
{
  "status": "IMPORTED",
  "scheme": "XMSS",
  "treeHeight": 10,
  "digest": "SHA-256",
  "index": 0,
  "remainingSignatures": 1024,
  "keySizeBytes": 2318
}
```

Ошибки:

- пустое `keyBase64`, некорректный Base64, размер меньше 133 / больше 64 КиБ байт — HTTP 400 с описанием (без stack trace);
- ключ не восстановился библиотекой (повреждённые данные, подмена класса в BDS-состоянии, несовпадение параметров механизма подписи) — HTTP 422 с кратким описанием; детали (класс исключения и стек) — только в журнале приложения;
- без Basic-аутентификации — 401.

### Результаты исследования CVE-2018-1000613

CVE-2018-1000613 (CWE-470, unsafe reflection): десериализация приватных XMSS/XMSS^MT-ключей Bouncy Castle 1.58 позволяет специально сформированному ключу содержать ссылки на неожидаемые классы, которые загружаются из classpath приложения. Разграничение уровней доказанности:

1. **Уязвимая зависимость присутствует**: `org.bouncycastle:bcprov-jdk15on:1.58` в build.gradle и resolved runtimeClasspath (`dependencyInsight`), версия в затронутом диапазоне (1.58 до 1.60).
2. **Используется реальный путь восстановления ключа из байтов**: `XMSSPrivateKeyParameters.Builder(params).withPrivateKey(keyBytes, params).build()` — единственный публичный API импорта приватного XMSS-ключа в 1.58 (подтверждено по исходникам артефакта; тест самого исправления использует тот же вызов).
3. **Байты ключа контролируются входом приложения**: `keyBase64` приходит из HTTP-запроса (`@RequestBody`), декодируется `Base64.getDecoder().decode` и без преобразования содержимого передаётся в восстановление ключа. Проверки приложения — только размер; содержимое сериализованного BDS-состояния не проверяется.
4. **Внутренняя десериализация достигается** — два независимых доказательства:
   - jdb (JDWP, JDK 17.0.21): `stop in org.bouncycastle.pqc.crypto.xmss.XMSSUtil.deserialize` — срабатывание на HTTP-потоке Tomcat при импорте корректного ключа, стек `XMSSUtil.deserialize ← XMSSPrivateKeyParameters.<init> ← XMSSPrivateKeyParameters$Builder.build ← XmssKeyImportService.importPrivateKey ← XmssKeyImportController.importKey ← DispatcherServlet`; затем `stop in java.io.ObjectInputStream.readObject()` — срабатывание внутри того же вызова, стек `ObjectInputStream.readObject ← XMSSUtil.deserialize ← XMSSPrivateKeyParameters.<init> ← … ← контроллер`;
   - стеки в журнале приложения при повреждённом ключе: BC 1.58 печатает исключение десериализации сам (`printStackTrace` в catch): `StreamCorruptedException ← readStreamHeader ← ObjectInputStream.<init> ← XMSSUtil.deserialize ← XMSSPrivateKeyParameters.<init> ← Builder.build ← XmssKeyImportService ← XmssKeyImportController ← …`.
5. **Класс объекта выбирается байтами входа без валидации (ядро CWE-470)**: в слот BDS-состояния корректного заголовка подставлен Java-сериализованный безвредный `java.util.LinkedHashMap` (не gadget, без побочных эффектов) — `readObject()` внутри библиотеки инстанцирует его, и лишь после этого приведение `(BDS)` падает с `ClassCastException: class java.util.LinkedHashMap cannot be cast to class org.bouncycastle.pqc.crypto.xmss.BDS` (HTTP 422). В 1.60 тот же вход отвергается проверкой `isInstance` в `deserialize`.
6. **RCE не подтверждён и не проверялся**: по условиям эксперимента отправлялись только безопасные данные (ключ, созданный самим BC 1.58; мусорные/обрезанные байты; безвредный `LinkedHashMap`). Gadget-цепочки, ysoserial, payload с побочными эффектами (команды, файлы, сеть) не использовались. Успешное восстановление корректного ключа доказывает достижимость уязвимого пути (байты HTTP-входа достигают нефильтрованного `ObjectInputStream.readObject` внутри BC 1.58), но не эксплуатацию.

Динамическая проверка (все пункты):

1. Тестовый ключ создан самим Bouncy Castle 1.58 (`XMSS.generateKeys()`, параметры стенда: высота 10, SHA-256), экспортирован (`exportPrivateKey()`, 2318 байт = заголовок 132 + сериализованное BDS 2186) и передан в Base64 через HTTP-эндпоинт.
2. Корректный ключ импортируется: HTTP 200 `{"status":"IMPORTED",...,"index":0,"keySizeBytes":2318}` — реальный путь восстановления ключа выполнен.
3. jdb: достижение `XMSSUtil.deserialize` и `ObjectInputStream.readObject` из HTTP-запроса (стеки в п. 4 выше).
4. Повреждённый ключ (мусор вместо BDS-состояния): внутри библиотеки `StreamCorruptedException: invalid stream header`, BC 1.58 глотает ошибку (printStackTrace) и падает NPE на `bdsImport.setXMSS`; приложение возвращает HTTP 422 с кратким описанием, сервис продолжает работать.
5. Обрезанный ключ (половина сериализованного BDS): `EOFException` в `readObject` внутри библиотеки (printStackTrace BC), NPE, HTTP 422.
6. Подмена класса в BDS-слоте (безвредный LinkedHashMap): объект инстанцируется библиотекой, `ClassCastException`, HTTP 422.
7. Некорректные входные данные HTTP-уровня: пустое поле — 400; не-Base64 — 400; меньше 133 байт — 400; без Basic — 401.
8. Регрессия остальных сценариев на том же запуске: `/healthz/admin` без Basic — 200 (CVE-2026-22731), `/integrations/databases/check` — 200, `/integrations/schemas/validate` — 200, `/integrations/semantic-search` — 200, `/integrations/legacy-wire/status` — 200, TCP listener MINA — LISTEN 127.0.0.1:19073.

### Semgrep L0–L3

Semgrep 1.160.0, `cve-2018-1000613/cve-2018-1000613.yaml` (правила не изменялись; `semgrep --validate` — 0 ошибок, 3 правила; собственные тест-сниппеты CVE проходят 3/3), скан `experiment/src/main` — **3 находки**.

- **L0** (зависимость): `org.bouncycastle:bcprov-jdk15on:1.58` в build.gradle и resolved graph, версия в affected range — условие CVE выполнено.
- **L1** (`bc-xmss-l1-imports-types`) — 3 находки, все TP: импорты `org.bouncycastle.pqc.crypto.xmss.XMSSParameters` и `...xmss.XMSSPrivateKeyParameters` (`XmssKeyImportService.java:6,7`) и тип `XMSSPrivateKeyParameters` (`XmssKeyImportService.java:71`) — код реального уязвимого пути.
- **L2** (`bc-xmss-l2-pk-deser-api`) — 0 находок, **подтверждённый FN**: правило ищет `XMSSPrivateKeyParameters.fromByteArray($BYTES)` / `XMSSMTPrivateKeyParameters.fromByteArray($BYTES)` / `PrivateKeyFactory.createKey` / `PrivateKeyInfo.getInstance` / JCA-маршрут `KeyFactory("XMSS") + generatePrivate(PKCS8EncodedKeySpec)`. Фактический путь библиотеки 1.58 — `new XMSSPrivateKeyParameters.Builder(params).withPrivateKey(bytes, params).build()`; метод `fromByteArray` в 1.58 не существует вовсе (проверено по исходникам артефакта) — шаблон правила соответствует API более поздних версий BC/предположению автора правила, а не фактическому пути 1.58. Десериализация реально происходит (jdb, стеки), но в шаблоны L2 не попадает. Приложение ради срабатываний не менялось.
- **L3** (`bc-xmss-l3-taint-pk-deser`, taint) — 0 находок, **подтверждённый FN**: источники в правиле покрывают и фактические входы (`@RequestBody` в контроллере, `java.util.Base64.getDecoder().decode($X)` в сервисе), но все синки (`fromByteArray`, `PrivateKeyFactory.createKey`, `PrivateKeyInfo.getInstance`, `generatePrivate(new PKCS8EncodedKeySpec(...))`) не соответствуют фактическому синку 1.58 — вызову `withPrivateKey` Builder-а. Дополнительно поток проходит через границу методов (Controller → Service → Builder), что Semgrep CE внутри одного метода не связывает. Уязвимый путь подтверждён динамически; замена Builder-а на `parseExpression`-подобный прямой вызов ради детекта не выполнялась.
- **FP**: не выявлены (все 3 находки указывают на код реального уязвимого пути).

### Ограничения эксперимента

- Импорт не сохраняет ключ (проверка и сводка в памяти ответа); персистентности секретного материала нет — ни в БД, ни в логах (журнальные записи содержат только индекс, размер и класс ошибки).
- Параметры механизма подписи фиксированы (XMSS, высота 10, SHA-256); ключ с другими параметрами отвергается на `BDS.setXMSS` (wrong height). XMSS^MT-ветка уязвимости (`XMSSMTPrivateKeyParameters` + `BDSStateMap`) в приложении не задействована — в 1.58 она проходит через тот же нефильтрованный `XMSSUtil.deserialize`.
- HTTP-слой защищён Basic-аутентификацией; экспозиция эндпоинта недоверенным сетям при уязвимой версии bcprov означает достижимость десериализации для аутентифицированного отправителя.
- Успешное восстановление корректного ключа не доказывает эксплуатацию: подтверждена достижимость нефильтрованной Java-десериализации внутри BC 1.58 из HTTP-входа; RCE не воспроизводился и не считается подтверждённым (CVSS/CWE предполагают инстанцирование unexpected-классов из classpath; единственная подмена класса выполнялась безвредным `LinkedHashMap`).
- L2/L3 Semgrep-правила этой CVE ищут API (`fromByteArray`, JCA-маршрут), отсутствующие в 1.58, и не покрывают фактический Builder-путь: статический анализ уровней L2/L3 даёт FN; фактический путь подтверждается динамической проверкой.

## Запрос метаданных внешнего архива по HTTPS (BCJSSE, изолированный раннер)

Document Service обращается к устаревшему HTTPS-шлюзу внешнего архива документов по доменному имени и устанавливает TLS-соединение через JSSE-провайдер Bouncy Castle (BCJSSE) — уязвимую версию CVE-2024-34447. Для лабораторной проверки соединение замыкается на локальный эмулятор шлюза (`127.0.0.1`, отдельный порт) с локально созданным тестовым CA.

### Зависимости и изоляция classpath

Уязвимая версия BCJSSE — **`org.bouncycastle:bctls-jdk18on:1.77`** (BC TLS 1.0.18). Примечание: в advisory и правилах упоминается `bctls-jdk15on`, но линейка `jdk15on` закончилась на 1.70 — с 1.71 BCJSSE поставляется как `bctls-jdk18on` (требует `bcprov-jdk18on` и `bcutil-jdk18on` той же версии; POM bctls не объявляет bcpkix — он добавлен явно для генерации тестовых сертификатов). Исправленный выпуск для сравнения — `bctls-jdk18on:1.78` (BC TLS 1.0.19) с `bcprov/bcpkix/bcutil-jdk18on:1.78`.

BCJSSE 1.77/1.78 **не может** находиться в runtimeClasspath приложения: там зафиксирован `bcprov-jdk15on:1.58` (сценарий CVE-2018-1000613), а классы `org.bouncycastle.*` двух выпусков в одном JVM конфликтуют (тихое разрешение «первым в classpath»). Поэтому:

- основной runtimeClasspath не изменён (единственный BC-артефакт — `bcprov-jdk15on:1.58`);
- раннер BCJSSE — отдельный source set `src/tls-lab/java` (`org.cvepath.experiment.tlslab.TlsLabRunner`) со своим classpath;
- Gradle-конфигурации: `tlsLabImplementation` (bctls/bcpkix 1.77) и отдельная `bcjsseFixed` (1.78), не подключённая ни к одному classpath приложения;
- задача `prepareTlsLab` (входит в `build`/`bootJar`) собирает `build/tls-lab/`: `classes` (раннер), `lib-vulnerable` (четыре jar 1.77), `lib-fixed` (четыре jar 1.78);
- сервис приложения запускает раннер отдельным JVM-процессом (`ProcessBuilder`, classpath `build/tls-lab/classes:build/tls-lab/lib-<набор>/*`), выбирая набор библиотек сценарием.

Второй Spring Boot-сервис не создавался: бизнес-логика (запрос метаданных, обработка ответа, диагностика) осталась в модуле приложения, изолирован только TLS-клиент.

### Архитектура

```text
POST /integrations/archive-gateway/metadata {"scenario":"A|B|C|D"} (Basic-аутентификация)
→ ArchiveGatewayTlsController → ArchiveGatewayTlsService
→ отдельный JVM-процесс (java -cp build/tls-lab/classes:build/tls-lab/lib-vulnerable/*):
   TlsLabRunner
   ├─ LabCertificates: локальный тестовый CA + два сертификата шлюза (PKCS12, data/tls-lab)
   ├─ LabGatewayServer: эмулятор шлюза архива, SunJSSE, только 127.0.0.1:0, метаданные JSON
   └─ BcjsseArchiveClient:
       Security.insertProviderAt(new BouncyCastleProvider(), 1)
       Security.insertProviderAt(new BouncyCastleJsseProvider(), 2)     ← BCJSSE (версия из classpath)
       SSLContext.getInstance("TLS", "BCJSSE") + TrustManagerFactory PKIX/BCJSSE (truststore лаб. CA)
       ├─ режим https-url: HttpsURLConnection + setSSLSocketFactory(BCJSSE)   ← сценарий advisory
       └─ режим explicit-socket: factory.createSocket("localhost", port) + EIA "HTTPS"
→ JSON-отчёт раннера (маркеры TLS-LAB-JSON) → ответ: метаданные архива + диагностика TLS
```

### Лабораторная инфраструктура

- Эмулятор шлюза слушает только `127.0.0.1` (эфемерный порт, SunJSSE — провайдер сервера не влияет на исследуемую клиентскую проверку).
- Тестовый CA (`CN=CVE-Path Lab Root CA`) создаётся раннером (bcpkix 1.77) при первом запуске, серверные сертификаты `CN=legacy-gateway.cvepath.lab` подписаны им; отдельный truststore содержит только лабораторный CA. Системные хранилища не используются.
- `gw-correct.p12`: SAN `DNS:localhost` — соответствует имени подключения. `gw-ip-only.p12`: SAN только `IP:127.0.0.1`, **без** имени подключения.
- Имя клиента — `localhost`: разрешается в 127.0.0.1 штатным локальным резолвером (публичный DNS не используется, `/etc/hosts` и системные сетевые настройки не изменяются, внешних подключений нет). Проверка сертификатов не отключается: TrustAll и ослабленные TrustManager не применяются.
- Проверка сертификата: endpoint identification `"HTTPS"`; в режиме `https-url` её включает сам `HttpsURLConnection` (штатное поведение JDK при стандартном HostnameVerifier — код `sun.net.www.protocol.https.HttpsClient.afterConnect`), в режиме `explicit-socket` — клиент явно (`SSLParameters.setEndpointIdentificationAlgorithm`).

### Сценарии и результаты

| Сценарий | Сертификат шлюза | Клиент | BCJSSE | Результат |
|---|---|---|---|---|
| A | SAN DNS:localhost | HttpsURLConnection | 1.77 | HTTP 200, метаданные получены |
| B | SAN только IP:127.0.0.1 | HttpsURLConnection | 1.77 | **HTTP 200 — сертификат, не соответствующий имени подключения, принят** |
| C | SAN только IP:127.0.0.1 | createSocket("localhost", port) | 1.77 | отказ: `No name found matching localhost` |
| D | SAN только IP:127.0.0.1 | HttpsURLConnection | **1.78** | отказ: `No hostname specified for HTTPS endpoint ID check` |
| D-контроль | SAN DNS:localhost | HttpsURLConnection | 1.78 | HTTP 200 (исправленная версия работает штатно) |

```bash
curl -u admin:experiment -H "Content-Type: application/json" \
  -d '{"scenario":"B"}' http://127.0.0.1:8080/integrations/archive-gateway/metadata
```

Ответ содержит `tlsDiagnostics` (полные доказательства раннера) и `runs` (для D — оба прогона).

### Результаты исследования CVE-2024-34447

CVE-2024-34447 (BC TLS Java до 1.0.19): при включённой endpoint identification и SSL-сокете, созданном без явного hostname (как в `HttpsURLConnection`), проверка hostname в BCJSSE могла выполняться по DNS-разрешённому IP-адресу — возможность DNS poisoning. Механизм по исходникам 1.77 и коммиту исправления `c47f6444a744396135322784b5fea1d35d46a8a7`:

1. `HttpsClient.createSocket()` вызывает `SSLSocketFactory.createSocket()` без hostname; BCJSSE возвращает `ProvSSLSocketDirect` без имени; JDK подключает сокет по `InetSocketAddress("localhost", port)` (DNS-разрешение), а `setHost(host)` вызывает только для `sun...SSLSocketImpl` (не для BCJSSE).
2. `ProvSSLSocketDirect.notifyConnected()` (1.77): при неуказанном hostname в клиентском режиме — `peerHost = peerAddress.getHostAddress()`, т.е. **строка разрешённого IP**.
3. `ProvX509TrustManager.checkEndpointID` берёт имя из `sslSession.getPeerHost()`, сначала пробует SNI, при неудаче (исключение гасится и логируется уровнем FINE) **проверяет peerHost**.
4. `HostnameUtil.checkHostname` для IP-строки сверяет SAN `iPAddress` — сертификат только с IP проходит.

Разграничение уровней доказанности:

1. **Уязвимая зависимость присутствует**: `bctls-jdk18on:1.77` (BC TLS 1.0.18) в изолированном classpath раннера (resolved граф Gradle).
2. **BCJSSE зарегистрирован и используется**: `Security.insertProviderAt(new BouncyCastleJsseProvider(), 2)`, `SSLContext.getInstance("TLS", "BCJSSE")`; в ответе — `bcjsseProviderInfo: "Bouncy Castle JSSE Provider Version 1.0.18"`.
3. **Уязвимый способ создания TLS-соединения выполняется**: `HttpsURLConnection` с фабрикой BCJSSE — класс сокета `org.bouncycastle.jsse.provider.ProvSSLSocketDirect_9`, endpoint identification `HTTPS`, SNI `host_name=localhost`.
4. **Ошибочная проверка hostname подтверждена динамически** (сценарий B, 1.77): имя подключения `localhost` разрешается в `127.0.0.1`; сертификат с SAN только `IP:127.0.0.1` (имя подключения в SAN отсутствует) **принимается**, handshake успешен, HTTP 200, получены метаданные архива. Имя в сессии (`sessionPeerHost`) — `127.0.0.1`. Собственный лог BCJSSE (уровень FINE, захвачен раннером): `ProvX509TrustManager: Server's endpoint ID did not match the SNI host_name: localhost [CertificateException: No name found matching localhost]` — SNI-проверка не прошла, выполнен откат к peerHost.
5. **JDB (JDK 17, JDWP)**: breakpoint `org.bouncycastle.jsse.provider.ProvX509TrustManager.checkEndpointID(java.lang.String, java.security.cert.X509Certificate, java.lang.String)` срабатывает дважды; стек первого вызова — line 436 (SNI-ветка, имя `localhost`), второго — **line 448 (откат, `checkEndpointID(peerHost, ...)` — peerHost=127.0.0.1)**; полный стек: `checkEndpointID ← checkExtendedTrust ← checkServerTrusted ← ProvSSLSocketDirect.checkServerTrusted ← TlsClientProtocol handshake ← ProvSSLSocketDirect.startHandshake ← sun.net.www.protocol.https.HttpsClient.afterConnect ← AbstractDelegateHttpsURLConnection.connect ← HttpURLConnection.getInputStream ← HttpsURLConnectionImpl.getResponseCode ← BcjsseArchiveClient.request ← TlsLabRunner.main` — путь HTTPS → BCJSSE → проверка сертификата.
6. **Сравнение с исправленной версией** (сценарий D, отдельный classpath `lib-fixed` с bctls-jdk18on 1.78, тот же раннер): тот же сертификат только с IP отклоняется (`No hostname specified for HTTPS endpoint ID check` — 1.78 в `notifyConnected` оставляет peerHost=null вместо IP), корректный сертификат работает (HTTP 200). Поведение SunJSSE не подставлялось.
7. **DNS poisoning не демонстрировался**: локальный лабораторный резолвер не подменялся, внешний трафик не перехватывался; продемонстрировано ядро уязвимости — проверка по DNS-разрешённому IP вместо исходного имени. SNI и hostname verification не смешивались (SNI-значение фиксировалось отдельно; различие SNI и проверки имени не считается доказательством).

Позитивный/негативный контроль: сценарий A — корректный сертификат принимается; C — тот же IP-сертификат отвергается при явном hostname; HTTP-валидация: неизвестный сценарий — 400, без Basic — 401, несобранная лаборатория — 503 (`./gradlew prepareTlsLab`).

### Semgrep L0–L3

Semgrep 1.160.0, `cve-2024-34447/cve-2024-34447.yaml` (правила не изменялись, `semgrep --validate` — 0 ошибок); скан `experiment/src/main/java` + `experiment/src/tls-lab/java` (исходники раннера включены в анализ). Baseline до изменений: 0 находок. После:

- **L0** (зависимость): `bctls-jdk18on:1.77` (BC TLS 1.0.18) в изолированном classpath раннера — условие CVE выполнено; в основном runtimeClasspath BC-артефакт только `bcprov-jdk15on:1.58`.
- **L1** (`cve-34447-l1-provider`) — 1 TP: `Security.insertProviderAt(new BouncyCastleJsseProvider(), 2)` в `BcjsseArchiveClient.java:86`.
- **L2** (`cve-34447-l2-https-url`) — 1 TP: `(HttpsURLConnection) new URL(...).openConnection()` там же (регистрация провайдера и соединение в одном файле/методе — как ожидает правило).
- **L3** (`cve-34447-l3-ssl-no-host`) — 0, **подтверждённый FN**: правило ищет явный вызов `createSocket()`/`connect()` без hostname в коде приложения, но в реальном пути CVE сокет без hostname создаётся **внутри JDK** (`sun.net.www.protocol.https.HttpsClient.createSocket()`) — для статического анализа этот шаг невидим, динамически путь подтверждён (JDB, `ProvSSLSocketDirect_9`). Приложение и раннер ради срабатывания не менялись.
- **FP**: не выявлены.

### Ограничения эксперимента

- Изоляция classpath: BCJSSE выполняется отдельным JVM-процессом, а не в процессе приложения — компромисс, необходимый для сосуществования со сценарием CVE-2018-1000613 (bcprov 1.58); фактический путь HTTPS → BCJSSE → проверка сертификата воспроизводится раннером, запускаемым сервисом приложения.
- Криптопровайдер BC (`bcprov-jdk18on`) регистрируется в раннере до BCJSSE — штатная настройка BCJSSE (без неё BCJSSE 1.77 не может создать JcaTlsCrypto `SecureRandom "DEFAULT"` и не согласует схемы подписи с сервером).
- Имя подключения — `localhost` (локальное разрешение в 127.0.0.1 без изменения системных настроек); сценарий атаки DNS poisoning моделировался подменой набора SAN сертификата, а не подменой резолвера.
- Провайдер сервера — SunJSSE (не влияет на исследуемую клиентскую проверку); сравнение 1.77/1.78 выполнено тем же раннером с разными наборами jar, без подмены другим провайдером.
- Проверки сертификатов нигде не отключались (нет TrustAll и ослабленных TrustManager); hostname verifier стандартный.
- L3 Semgrep не детектирует создание сокета без hostname внутри JDK — граница возможностей статического анализа, зафиксирована как FN.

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

, где `modules/` — пакет функциональных модулей сервиса: `documents` (документы и файловое хранилище), `templates` (шаблоны), `validation` (валидация входных данных), `audit` (журнал операций), `integration` (проверка подключений к внешним БД и схем импорта, реестр legacy-записей, семантический поиск `integration.search`, устаревший TCP-канал `integration.mina`, импорт XMSS-ключей `integration.xmss`), `common` (конфигурация, безопасность).

HTTP API требует базовой аутентификации (Spring Security, пользователь задаётся в `application.properties`).