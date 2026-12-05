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

, где `modules/` — пакет функциональных модулей сервиса: `documents` (документы и файловое хранилище), `templates` (шаблоны), `validation` (валидация входных данных), `audit` (журнал операций), `integration` (проверка подключений к внешним БД и схем импорта, реестр legacy-записей, семантический поиск `integration.search`), `common` (конфигурация, безопасность).

HTTP API требует базовой аутентификации (Spring Security, пользователь задаётся в `application.properties`).