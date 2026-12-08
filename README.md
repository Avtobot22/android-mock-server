# Android Mock Server

Библиотека HTTP-моков для Android и JVM. В Kotlin-коде вы описываете, какой ответ должен получить запрос, и подключаете правила к OkHttp или Ktor Client. Так можно разрабатывать приложение без готового бэкенда, показывать демо и проверять клиентский код.

Для OkHttp есть два режима: безпортовый `MockInterceptor` и отдельный HTTP-транспорт `LoopbackMockServer` на `127.0.0.1` с динамическим портом. Второй нужен для штатного `Authenticator`, повторных запросов и сетевых timeout. Ktor использует безпортовый `MockEngine`. Во всех режимах правила и сценарии обслуживает тот же `RuleEngine`.

Если правила нет, результат ядра - `NoMatchingRule`. Перехватчик и Ktor завершают вызов типизированной ошибкой; loopback-транспорт возвращает диагностический HTTP 599 с отдельным заголовком. Обращения к upstream нет. Обычные HTTP `404` или `503` задаются ответом в правиле.

## Содержание

- [Как обрабатывается запрос](#как-обрабатывается-запрос)
- [Подключение](#подключение)
- [Быстрый старт с OkHttp и Retrofit](#быстрый-старт-с-okhttp)
- [HTTP-транспорт и OkHttp Authenticator](#http-транспорт-и-okhttp-authenticator)
- [Ktor Client](#подключение-ktor-client)
- [Правила и ответы](#правила-и-ответы)
- [Тела из Android assets](#тела-ответов-из-android-assets)
- [Обновление правил](#обновление-правил)
- [Ограничения и ошибки](#ограничения-и-ошибки)
- [Локальная разработка](#локальная-разработка)
- [Публикация релиза](#публикация-релиза)

## Что есть в проекте

| Модуль | Что делает |
| --- | --- |
| `mock-core` | Хранит правила, сопоставляет запросы, выбирает ответы и ведёт счётчики сценариев. Содержит Kotlin DSL; не зависит от Android, OkHttp и Ktor. |
| `mock-okhttp` | Подключает правила через interceptor OkHttp. Работает и с Retrofit, если передать ему этот клиент. |
| `mock-okhttp-server` | Запускает loopback HTTP-сервер на MockWebServer и сохраняет штатные OkHttp auth/follow-up и сетевые timeout. |
| `mock-ktor` | Создаёт Ktor `MockEngine` для отдельного `HttpClient`. |

## Как обрабатывается запрос

1. Приложение создаёт `RuleEngine`, описывает правила через `mockRules` и публикует их через `replaceRules`.
2. Адаптер OkHttp или Ktor переводит запрос в снимок: метод, URL, заголовки и доступные байты тела.
3. Движок ищет первое подходящее правило и выбирает ответ. Для последовательности ответов он также увеличивает счётчик сценария.
4. Адаптер выдерживает заданную задержку и возвращает ответ в привычном формате клиента. Если правила нет, возвращает типизированную ошибку вызова или диагностический HTTP-ответ выбранного транспорта.

Приложение продолжает обращаться к тому же API своего сетевого клиента. Мок определяется правилами, а не отдельной функцией загрузки данных. Движок и клиенты сохраняйте на время нужного сценария: создание нового движка начинает его счётчики с нуля.

## Подключение

SDK публикуется в GitHub Packages. В `settings.gradle.kts` приложения добавьте Maven-репозиторий в существующий блок `dependencyResolutionManagement`:

```kotlin
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            name = "githubPackages"
            url = uri("https://maven.pkg.github.com/avtobot22/android-mock-server")
            credentials(PasswordCredentials::class)
            content { includeGroup("io.github.avtobot22.androidmock") }
        }
    }
}
```

Для скачивания сохраните имя пользователя GitHub и personal access token (classic) с правом `read:packages` в `~/.gradle/gradle.properties`. У аккаунта должен быть доступ к пакету.

```properties
githubPackagesUsername=YOUR_GITHUB_LOGIN
githubPackagesPassword=YOUR_TOKEN
```

В GitHub Actions эти свойства можно передать через `ORG_GRADLE_PROJECT_githubPackagesUsername` и `ORG_GRADLE_PROJECT_githubPackagesPassword`. Для чтения через `GITHUB_TOKEN` workflow должен иметь `packages: read`, а его репозиторий - доступ к пакету. [Документация GitHub Packages](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-gradle-registry)

Выберите в `build.gradle.kts` нужный модуль и укажите версию опубликованного релиза. `0.1.0` здесь приведена для примера.

```kotlin
val mockSdkVersion = "0.1.0"
dependencies {
    // Правила и DSL без сетевого адаптера
    implementation("io.github.avtobot22.androidmock:mock-core:$mockSdkVersion")
    // Перехватчик OkHttp
    implementation("io.github.avtobot22.androidmock:mock-okhttp:$mockSdkVersion")
    // Loopback HTTP-сервер со штатным OkHttp Authenticator
    implementation("io.github.avtobot22.androidmock:mock-okhttp-server:$mockSdkVersion")
    // MockEngine для Ktor Client
    implementation("io.github.avtobot22.androidmock:mock-ktor:$mockSdkVersion")
}
```

Каждый адаптер подключает `mock-core` транзитивно. `mock-okhttp` и `mock-okhttp-server` поставляются отдельно. В Android замените `implementation` на `debugImplementation`, если моки нужны только в debug-сборке. Зависимости, которые использует основной код приложения, объявляйте в его обычной конфигурации. Retrofit и его converter подключает приложение.

## Быстрый старт с OkHttp

Создайте `app/src/debug/kotlin/com/example/network/ApiClient.kt`:

```kotlin
package com.example.network

import dev.androidmock.core.dsl.mockRules
import dev.androidmock.core.engine.RuleEngine
import dev.androidmock.okhttp.MockInterceptor
import okhttp3.OkHttpClient

fun createApiClient(): OkHttpClient {
    val engine = RuleEngine()
    val rules = mockRules {
        rule(id = "users", path = "/v1/users") {
            match {
                method("GET")
                host("api.example.test")
                query { containsValue("page", "1") }
            }
            respond {
                header("Content-Type", "application/json; charset=utf-8")
                bodyText("""{"users":[{"id":1,"name":"Ada"}]}""")
            }
        }
    }
    engine.replaceRules(rules)
    return OkHttpClient.Builder()
        .addInterceptor(MockInterceptor(engine))
        .build()
}
```

Обычный запрос к этому клиенту получит заданный JSON. Синхронный `execute()` на Android вызывайте вне главного потока:

```kotlin
import okhttp3.OkHttpClient
import okhttp3.Request

fun loadUsers(client: OkHttpClient): String {
    val request = Request.Builder()
        .url("https://api.example.test/v1/users?page=1")
        .build()
    return client.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        checkNotNull(response.body).string()
    }
}
```

Для release создайте `app/src/release/kotlin/com/example/network/ApiClient.kt` с той же фабрикой:

```kotlin
package com.example.network

import okhttp3.OkHttpClient

fun createApiClient(): OkHttpClient = OkHttpClient.Builder().build()
```

Общий код в `src/main` вызывает `createApiClient()` и сохраняет клиент для дальнейших запросов. Типы библиотеки моков остаются в `src/debug`. Если нужно переключать моки и реальную сеть во время работы, создавайте другой клиент и передавайте его вызывающему коду.

`MockInterceptor` подключается через `addInterceptor`. Interceptors перед ним могут изменить запрос; расположенные после него не вызываются. Для Retrofit передайте этот `OkHttpClient` в `.client(client)` при создании `Retrofit.Builder`. Ответ из `bodyJson` не заменяет converter, который Retrofit использует для чтения DTO.

Например, сервис Retrofit может получать тот же ответ `/v1/users?page=1`:

```kotlin
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET

interface UsersApi {
    @GET("v1/users?page=1")
    suspend fun users(): Response<ResponseBody>
}

fun createUsersApi(client: OkHttpClient): UsersApi = Retrofit.Builder()
    .baseUrl("https://api.example.test/")
    .client(client)
    .build()
    .create(UsersApi::class.java)
```

Здесь используется сырое `ResponseBody`, поэтому JSON-converter не нужен. Для метода, возвращающего DTO, настройте converter приложения. Прочитанное тело ответа закрывайте обычным способом.

## HTTP-транспорт и OkHttp Authenticator

`MockInterceptor` возвращает ответ из application interceptor до внутреннего `RetryAndFollowUpInterceptor` OkHttp. Его `401` виден приложению, но не вызывает встроенный `Authenticator`. Этот контракт сохранён и проверен отдельным regression-тестом. Перестановка application interceptors его не меняет; `addNetworkInterceptor(MockInterceptor(...))` нарушает контракт OkHttp.

`mock-okhttp-server` принимает настоящие HTTP-запросы на IPv4 loopback. Приложение сохраняет свою конфигурацию `OkHttpClient`, включая authenticator, и передаёт Retrofit локальную `baseUrl`:

```kotlin
import dev.androidmock.core.dsl.mockRules
import dev.androidmock.core.engine.RuleEngine
import dev.androidmock.okhttp.server.LoopbackMockServer
import okhttp3.Authenticator
import okhttp3.OkHttpClient
import retrofit2.Retrofit

// Вызывайте вне Android main thread. Владельцем server остаётся debug composition root.
fun createMockRetrofit(createAuthenticator: (okhttp3.HttpUrl) -> Authenticator): Pair<LoopbackMockServer, Retrofit> {
    val engine = RuleEngine().apply {
        replaceRules(mockRules {
            rule("private", "/private") {
                match { headers { contains("Authorization", "Bearer A2") } }
                priority(10)
                respond { bodyText("ok") }
            }
            rule("unauthorized", "/private") { respond { status(401) } }
        })
    }
    val server = LoopbackMockServer(engine, logicalBaseUrl = "https://api.example.test/")
    server.start()
    try {
        val client = OkHttpClient.Builder().authenticator(createAuthenticator(server.baseUrl)).build()
        val retrofit = Retrofit.Builder().baseUrl(server.baseUrl).client(client).build()
        return server to retrofit
    } catch (failure: Throwable) {
        server.close()
        throw failure
    }
}
```

Converter для DTO добавляет приложение. После `401` реальный OkHttp вызывает переданный `Authenticator`; SDK не получает токены, не делает refresh и не выбирает условия повтора. Authenticator должен ограничивать follow-up и возвращать `null`, если авторизация больше не может помочь. В [интеграционном тесте](mock-okhttp-server/src/test/kotlin/dev/androidmock/okhttp/server/LoopbackAuthenticatorTest.kt) показаны refresh через отдельный Retrofit-клиент и повтор с новым токеном. Фабрика `createAuthenticator` получает локальную базу, чтобы настроить refresh API приложения на этот же адрес. Основной и refresh-клиент используют один `server.baseUrl` и один engine. `MockInterceptor` в эти клиенты не устанавливается.

Публичный API: `LoopbackMockServer(engine, logicalBaseUrl: String? = null, maxRequestBytes: Long = 1_048_576L)`, `start()`, `baseUrl: HttpUrl`, `close()`. `start` вызывается один раз; `baseUrl` доступен только у запущенного сервера. `close` идемпотентно освобождает listener и принятые соединения; сервер нельзя перезапустить. Создание, запуск и закрытие выполняйте вне главного потока. Отдельно закройте принадлежащие приложению клиенты: сервер ими не владеет. Callback правил должен завершаться быстро: произвольный зависший пользовательский код сервер отменить не может.

### URL, тела и задержка

Физический адрес всегда `http://127.0.0.1:<dynamic-port>/`. `logicalBaseUrl` принимает только HTTP(S) origin: корневой путь `/`, без credentials, query и fragment. Ошибочная настройка отклоняется в конструкторе. При `logicalBaseUrl = "https://api.example.test:8443/"` ядро видит scheme `https`, host `api.example.test` и port `8443`; encoded path и query остаются от реального запроса. Сетевой `Host` остаётся физическим. Префикс пути в логической базе запрещён: `/api/private` и `/private` - разные правила. Без логической базы engine видит физический URL. Никакого TLS-соединения с логическим хостом сервер не устанавливает.

Порядок и повторы query/headers сохраняются. Полученные байты тела доступны для matching без `RequestBodyCapture`; нулевое тело представлено как `Absent`. `maxRequestBytes` принимает значения `1..Int.MAX_VALUE` и ограничивает сохраняемый буфер запроса; при превышении ядро получает `Unavailable(TOO_LARGE)`, а не обрезанный JSON. Правила без body-условий могут совпасть. Лимит ограничивает память захвата, а не число переданных по TCP байтов. Лимиты ответов задаёт `EngineLimits`.

Ответ передаёт status, повторные headers и bytes. Служебные framing-заголовки рассчитывает транспорт; тела у `HEAD`, `204`, `304` нет. `bodyJson` и `bodyAsset` работают без изменений DSL. `ResponseSpec.delay` задерживает доставку заголовков, поэтому действуют реальные OkHttp read/call timeout и `Call.cancel()`. Ожидание происходит на серверном потоке и прерывается при закрытии сервера. Отмена клиента завершает клиентский вызов; серверный worker может оставаться в ожидании до конца задержки или `close()`. Слот сценария уже использован, даже если клиент отменил запрос. `replaceRules`, `upsertRule`, `resetScenarios` применяются к тому же engine без перезапуска listener.

### Диагностический HTTP 599

На `Decision.Fail` сервер возвращает **внутренний debug-протокол**, а не статус backend:

```text
HTTP 599
X-Android-Mock-Failure: NoMatchingRule
```

Значение заголовка - одно из `NoMatchingRule`, `InvalidRequest`, `CallbackFailure`, `InvalidResponse`. Ответ не содержит URL, query, request headers/body, exception message или stack trace. `MockServerFailureProtocol.failureName(response)` проверяет статус и известное значение маркера. В debug error mapper потребителя преобразуйте его в свою ошибку конфигурации (например, `MockConfigurationFailure`) до обычного разбора HTTP-ошибок. Сам SDK не вводит доменную ошибку Quizman. Отсутствующий сервер или отказ соединения остаются сетевой ошибкой, без этого маркера. Не используйте зарезервированную комбинацию status/header для обычного правила.

### Android debug и ограничения транспорта

Сервер и fixtures подключаются через `debugImplementation` и `src/debug`; release не должен ссылаться на них. В debug manifest требуется `android.permission.INTERNET`. Для Android 24+ разрешите cleartext только loopback в debug network security config:

```xml
<!-- src/debug/res/xml/mock_network_security_config.xml -->
<network-security-config>
    <base-config cleartextTrafficPermitted="false" />
    <domain-config cleartextTrafficPermitted="true">
        <domain includeSubdomains="false">127.0.0.1</domain>
    </domain-config>
</network-security-config>
```

```xml
<!-- src/debug/AndroidManifest.xml: объедините с debug manifest приложения -->
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <application android:networkSecurityConfig="@xml/mock_network_security_config" />
</manifest>
```

Существующую production HTTPS policy сохраняйте в основном manifest. Android 23 не поддерживает per-domain network security config; для приведённой конфигурации loopback используйте API 24+. На API 23 отдельной проверки требует debug-only разрешение cleartext, действующее на всё приложение. Для безпортового режима такое разрешение не нужно. На JVM Android cleartext-настройки не нужны. Здесь `127.0.0.1` - само устройство/эмулятор, `10.0.2.2` не используется.

Транспорт поддерживает обычный HTTP/1.1 REST на локальном TCP-порту. Логический HTTPS origin не создаёт TLS и не меняет secure-cookie policy клиента. TLS/HTTP2, WebSocket, сторонние загрузчики изображений и глобальная маршрутизация не входят в контракт. Только запросы на `baseUrl` попадут в этот engine. Сервер никогда не проксирует промах наружу; внешние URL, proxy и redirect-policy клиента контролирует приложение. Если сценарий содержит redirect, направляйте его на тот же loopback origin либо ограничивайте follow-up на стороне клиента. Совместимость с конкретным приложением-потребителем проверяется отдельно от JVM-тестов SDK.

## Подключение Ktor Client

Передайте тот же `RuleEngine` в `mockKtorEngine` при создании клиента:

```kotlin
import dev.androidmock.core.engine.RuleEngine
import dev.androidmock.ktor.mockKtorEngine
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText

fun createMockKtor(engine: RuleEngine): HttpClient = HttpClient(
    mockKtorEngine(engine)
) {
    expectSuccess = false
    // Здесь можно устанавливать плагины клиента приложения.
}

suspend fun loadKtorUsers(client: HttpClient): String =
    client.get("https://api.example.test/v1/users?page=1").bodyAsText()
```

Сначала опубликуйте правила через `engine.replaceRules(...)`. Ktor-клиент получает их как свой единственный транспорт; к уже созданному клиенту с реальным engine этот адаптер не добавляется. При завершении работы вызовите `client.close()`.

Один `RuleEngine` можно передать нескольким клиентам: они будут использовать общие правила и счётчики. Разные экземпляры независимы.

## Правила и ответы

`mockRules { ... }` строит и проверяет `List<Rule>`. Он не меняет работающий движок: готовый список нужно передать в `engine.replaceRules(rules)`.

У каждого правила есть уникальный непустой ID и точный путь, например `/v1/users`. Путь начинается с `/` и не содержит query или fragment. В `match` доступны условия для метода, схемы, хоста, порта, query, заголовков и байтов тела. Все условия должны выполняться одновременно; без `match` правило подходит к любому запросу с указанным путём.

Правила проверяются по убыванию `priority`, затем в порядке добавления. По умолчанию приоритет равен `0`. Выбирается первое совпавшее правило. Ошибка его обработчика завершает запрос; поиск другого ответа не продолжается.

### Условия запроса и приоритет

Условия помогают различать запросы к одному пути: например, создание заказа с нужным заголовком и телом. Следующий фрагмент размещается внутри `mockRules { ... }`:

```kotlin
rule("create-preview-order", "/v1/orders") {
    priority(20)
    match {
        method("POST")
        scheme("https")
        host("api.example.test")
        port(443)
        query { containsValue("preview", "true") }
        headers { contains("Accept", "application/json") }
        bodyExactUtf8("create")
    }
    respond {
        status(201)
        header("Content-Type", "application/json")
        bodyText("""{"orderId":42}""")
    }
}
rule("other-orders", "/v1/orders") {
    respond { status(400) }
}
```

Первое правило получит запрос `POST https://api.example.test/v1/orders?preview=true` с указанными заголовком и телом. Другие запросы к `/v1/orders` получат `400` от второго правила. Больший приоритет позволяет поставить частный случай перед общим. Для проверки тела в OkHttp нужно включить его захват, как показано [ниже](#ограничения-и-ошибки).

| Условие | Что сравнивается |
| --- | --- |
| `method`, `scheme`, `host`, `port` | Метод, схема HTTP(S), хост и эффективный порт URL. Метод нормализуется в верхний регистр, схема и хост сравниваются без учёта регистра. |
| `query { containsValue(name, value) }` | Есть хотя бы одна указанная пара. |
| `query { allValues(name, value) }` | Параметр есть, и все его значения равны указанному. |
| `query { exactList(...) }` | Совпадает весь список параметров, включая порядок и повторы. |
| `headers { contains(name, value) }` | Есть заголовок с таким значением. Регистр имени не учитывается, значения сравниваются точно. |
| `bodyExactUtf8(text)` / `bodyExactBytes(bytes)` | Всё доступное тело равно указанным байтам. |
| `bodyContainsUtf8(text)` / `bodyContainsBytes(bytes)` | Тело содержит указанную последовательность байтов. |
| `matching { request -> ... }` | Выполняется дополнительная проверка приложения. |

Например, для точного query `?tag=a&tag=b&flag&empty=` добавьте импорт `dev.androidmock.core.request.QueryEntry` и внутри `match` задайте:

```kotlin
query {
    exactList(
        QueryEntry("tag", "a"),
        QueryEntry("tag", "b"),
        QueryEntry("flag", null),
        QueryEntry("empty", ""),
    )
}
```

`null` означает параметр без `=`, пустая строка - пустое значение после `=`. Имена и значения query чувствительны к регистру; `+` остаётся плюсом. Путь сравнивается в закодированном виде: `/a` и `/%61` различаются.

Повторные блоки `match` добавляют условия. Два вызова `method("GET")` и `method("POST")` не задают альтернативу: используйте отдельные правила или `matching { it.method == "GET" || it.method == "POST" }`.

### Статус, заголовки и тело ответа

Через `respond` удобно задать постоянный ответ: успешную загрузку, пустой результат или HTTP-ошибку. В каждом правиле нужен ровно один вариант: `respond`, `roundRobin` или `respondWith`.

В блоке `respond` доступны:

| Операция | Результат |
| --- | --- |
| `status(code)` | Статус `200..599`, по умолчанию `200`. |
| `header(name, value)` | Добавление заголовка. Повторы сохраняются. |
| `bodyText(text)` | Текст в UTF-8; `Content-Type` задаётся отдельно. |
| `bodyBytes(bytes)` | Бинарное тело, например изображение или файл. |
| `bodyJson(...)` | JSON из сериализуемой модели. |
| `bodyAsset(path)` | Тело из файла через resolver приложения. |
| `delay(duration)` | Задержка перед доставкой ответа. |

Например, пустой ответ задаётся так, внутри `mockRules`:

```kotlin
rule("delete-order", "/v1/orders/42") {
    match { method("DELETE") }
    respond { status(204) }
}
```

Для `204` и `304` тело запрещено, включая пустой `bodyBytes`. Если тело не задано, оно отсутствует. Для `HEAD` адаптер возвращает статус и заголовки без байтов тела.

### JSON из модели

`bodyJson` сериализует готовую модель либо позволяет заполнить её поля в DSL. Подключите к модулю с моделями плагин `kotlin("plugin.serialization")` той же версии, что Kotlin.

```kotlin
import dev.androidmock.core.dsl.mockRules
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class UserDto(
    @SerialName("user_id") val id: Int,
    val name: String = "Guest",
    val roles: List<String>,
)

val jsonRules = mockRules {
    rule("ready-user", "/v1/users/1") {
        respond {
            bodyJson(UserDto(1, "Ada", listOf("reader")))
        }
    }
    rule("partial-user", "/v1/users/2") {
        respond {
            bodyJson<UserDto> {
                field("user_id", 2)
            }
        }
    }
}
```

Первое правило использует готовую модель. Во втором можно задать только поля, нужные для сценария: `name` будет `"Guest"`, а `roles` - пустым списком. Сначала применяется явно заданное поле, затем значение по умолчанию из модели, затем стабильное значение по типу. `field` принимает JSON-имя из `@SerialName`; для вложенных объектов есть `objectField`. Неверные типы, неизвестные и повторные поля отклоняются при построении правил. Правила заполнения пропусков реализованы в [JsonModelDefaults.kt](mock-core/src/main/kotlin/dev/androidmock/core/dsl/JsonModelDefaults.kt).

`bodyJson` добавляет `Content-Type: application/json; charset=utf-8`, если заголовок не задан явно. JSON превращается в байты до публикации правил.

### Последовательность ответов и задержка

`roundRobin` выдаёт ответы по кругу. Пример сначала вернёт `503`, затем `201`, затем снова `503`:

```kotlin
import dev.androidmock.core.dsl.mockRules
import kotlin.time.Duration.Companion.milliseconds

val orderRules = mockRules {
    rule("create-order", "/v1/orders") {
        match { method("POST") }
        roundRobin {
            response {
                status(503)
                bodyText("try again")
            }
            response {
                status(201)
                delay(250.milliseconds)
                bodyText("created")
            }
        }
    }
}
```

Это позволяет проверить повтор запроса после ошибки. Последовательность не заканчивается и не закрепляет последний ответ: она повторяется по кругу. `engine.resetScenarios()` начинает все последовательности заново. Слот выбирается атомарно и считается использованным даже при последующей отмене запроса; порядок доставки параллельных ответов не гарантируется.

У каждого правила свой счётчик. Если несколько запросов должны продвигать один сценарий, задайте общий ключ. Добавьте импорт `dev.androidmock.core.rule.ScenarioKey`, а внутри `mockRules` опишите:

```kotlin
rule("checkout-read", "/v1/checkout") {
    match { method("GET") }
    roundRobin {
        scenarioKey(ScenarioKey.Shared("checkout"))
        response { bodyText("read-first") }
        response { bodyText("read-second") }
    }
}
rule("checkout-write", "/v1/checkout") {
    match { method("POST") }
    roundRobin {
        scenarioKey(ScenarioKey.Shared("checkout"))
        response { bodyText("write-first") }
        response { bodyText("write-second") }
    }
}
```

Для `GET → POST → GET` общий счётчик выберет слоты `0 → 1 → 2`: ответы будут `read-first → write-second → read-first`. Каждое правило берёт элемент из своего списка по общему номеру. Другой движок с тем же именем ключа имеет независимый счётчик.

Задержку выполняет адаптер: OkHttp блокирует поток вызова, Ktor использует отменяемую coroutine `delay`. Прямой `engine.decide` не ждёт. Задержка должна быть конечной и неотрицательной.

### Ответ, зависящий от запроса

`respondWith` получает снимок запроса и контекст с ID выбранного правила. Используйте его, если один ответ нужно вычислять для разных параметров:

```kotlin
import dev.androidmock.core.dsl.mockRules
import dev.androidmock.core.request.HeaderEntry
import dev.androidmock.core.response.ResponseBody
import dev.androidmock.core.response.ResponseSpec

val dynamicRules = mockRules {
    rule("price", "/v1/price") {
        match { method("GET") }
        respondWith { request, context ->
            val currency = request.url.query
                .firstOrNull { it.name == "currency" }?.value ?: "USD"
            ResponseSpec(
                headers = listOf(HeaderEntry("Content-Type", "text/plain; charset=utf-8")),
                body = ResponseBody.Bytes(
                    "rule=${context.ruleId.value}; currency=$currency".toByteArray(Charsets.UTF_8)
                ),
            )
        }
    }
}
```

`/v1/price?currency=EUR` вернёт `rule=price; currency=EUR`, запрос без параметра - `rule=price; currency=USD`. Функции `matching` и `respondWith` выполняются синхронно и могут вызываться одновременно: они должны быть быстрыми, потокобезопасными и без I/O. Каждый вычисленный ответ проверяется по контракту и лимиту перед возвратом клиенту.

## Тела ответов из Android assets

Правила храните в `src/debug/kotlin`, файлы ответов - например, в `src/debug/assets/mock/bodies`. Вызов `bodyAsset("receipt.json")` получает байты через переданный приложением `BodyAssetResolver`:

```kotlin
import dev.androidmock.core.dsl.BodyAssetResolver
import dev.androidmock.core.dsl.mockRules

// resolver читает файл из assets и ограничивает размер прочитанных данных.
fun receiptRules(resolver: BodyAssetResolver) = mockRules(bodyAssets = resolver) {
    rule("receipt", "/v1/receipt") {
        match { method("GET") }
        respond {
            header("Content-Type", "application/json")
            bodyAsset("receipt.json")
        }
    }
}
```

Пример Android resolver ниже открывает файл внутри `mock/bodies`, читает его с лимитом и закрывает поток. Построение правил с assets выполняйте вне главного потока. После публикации ответы хранятся в памяти; новые запросы не читают файл повторно.

Такой resolver можно создать в debug-коде приложения и передать в `receiptRules`:

```kotlin
import android.content.Context
import dev.androidmock.core.dsl.BodyAssetResolver
import java.io.ByteArrayOutputStream

fun assetResolver(context: Context, maxBytes: Int = 1_048_576): BodyAssetResolver {
    require(maxBytes > 0)
    return BodyAssetResolver { path ->
        context.assets.open("mock/bodies/$path").use { input ->
            val output = ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0) break
                require(count <= maxBytes - output.size()) { "Mock asset too large" }
                output.write(chunk, 0, count)
            }
            output.toByteArray()
        }
    }
}
```

Например, положите `{"orderId":42}` в `src/debug/assets/mock/bodies/receipt.json`, затем выполните `engine.replaceRules(receiptRules(assetResolver(context)))` вне главного потока. Запрос `GET /v1/receipt` получит это тело.

DSL отклоняет абсолютные пути, `.` и `..`, пустые сегменты и обратную косую черту. Отсутствующий файл или ошибка чтения дают `ConfigurationException`. В JVM-тестах resolver может брать байты из ресурсов или памяти. Assets содержат тела ответов; JSON-манифесты правил и исполнение `.kts` не поддерживаются.

## Обновление правил

Сохраняйте экземпляр `RuleEngine`, переданный клиентам, и меняйте его правила через публичные операции:

```kotlin
import dev.androidmock.core.dsl.mockRules
import dev.androidmock.core.engine.RuleEngine
import dev.androidmock.core.rule.RuleId

fun updateUsers(engine: RuleEngine) {
    engine.replaceRules(mockRules {
        rule("users", "/v1/users") { respond { bodyText("first version") } }
    })

    val updatedRule = mockRules {
        rule("users", "/v1/users") { respond { bodyText("second version") } }
    }.single()
    engine.upsertRule(updatedRule)
    // Теперь уже созданные клиенты получают second version.

    engine.resetScenarios()
    engine.removeRule(RuleId("users"))
    // Без другого подходящего правила следующий запрос завершится NoMatchingRule.
}
```

`replaceRules` пригодится для переключения всего набора моков, `upsertRule` - для изменения одного ответа во время работы. Также можно добавить новое правило: передайте `upsertRule` правило с новым ID. `removeRule` убирает отдельный мок, а `resetScenarios` позволяет заново пройти циклический сценарий.

| Операция | Результат |
| --- | --- |
| `replaceRules(rules)` | Заменяет весь набор и сбрасывает все сценарии. Пустой список оставляет клиент без совпадающих правил. |
| `upsertRule(rule)` | Заменяет правило с тем же ID, сохраняя его место в порядке регистрации; новый ID добавляет в конец. Сбрасывает затронутые сценарные ключи. |
| `removeRule(id)` | Удаляет правило и сбрасывает его сценарный ключ. Возвращает `false`, если ID не найден. |
| `resetScenarios()` | Сбрасывает все счётчики, сохраняя правила. |

Для общего ключа `Shared` сброс затрагивает все правила с этим ключом. Обновление публикуется атомарно: уже начатый запрос может завершиться по старому набору, а следующий увидит новый. Ошибка построения или проверки сохраняет прежние правила и счётчики.

## Ограничения и ошибки

Сопоставление тела запроса работает по байтам, без семантического сравнения JSON. OkHttp по умолчанию не захватывает тело. Для небольшого повторяемого тела включите `RequestBodyCapture.REPEATABLE` в `MockInterceptor`; одноразовые, duplex-тела и тела неизвестной длины не читаются. Ktor предоставляет байты `OutgoingContent.ByteArrayContent`, а потоковые каналы не читает. Если тело недоступно или превышает лимит, условия тела не совпадут, но правило без этих условий может сработать.

Пример OkHttp-клиента с захватом тела для условий `bodyExact...` и `bodyContains...`:

```kotlin
import dev.androidmock.core.engine.RuleEngine
import dev.androidmock.okhttp.MockInterceptor
import dev.androidmock.okhttp.RequestBodyCapture
import okhttp3.OkHttpClient

fun createMockOkHttp(engine: RuleEngine): OkHttpClient = OkHttpClient.Builder()
    .addInterceptor(MockInterceptor(
        engine = engine,
        bodyCapture = RequestBodyCapture.REPEATABLE,
        maxRequestBytes = 1024 * 1024L,
    ))
    .build()
```

Захват вызывает `RequestBody.writeTo`, поэтому включайте его только для тел, чьё повторное создание безопасно.

| Лимит | По умолчанию | Настройка |
| --- | --- | --- |
| Тело одного ответа | 1 MiB | `EngineLimits.maxResponseBytes` |
| Сумма заранее заданных тел в таблице | 16 MiB | `EngineLimits.maxTableBytes` |
| Захватываемое тело запроса | 1 MiB | `maxRequestBytes` в `MockInterceptor`, `LoopbackMockServer` или `mockKtorEngine` |

`mockRules` проверяет набор с обычными `EngineLimits()`, поэтому увеличение лимитов целевого движка не позволяет строить через DSL ответы больше этих значений. Для больших ответов создавайте `Rule` напрямую. Вычисляемый ответ проверяется по лимиту одного ответа при каждом `decide`.

Ошибки построения и публикации дают `ConfigurationException`. Ошибки запроса содержат `MockFailure`: `InvalidRequest`, `NoMatchingRule`, `CallbackFailure` или `InvalidResponse`. В OkHttp они приходят как `MockIOException`, в Ktor - как `KtorMockException`; у обоих исключений есть поле `failure`. Loopback-транспорт вместо исключения передаёт описанный выше HTTP 599 с диагностическим маркером. HTTP-статус из правила остаётся обычным ответом; при `expectSuccess = true` Ktor дополнительно применяет собственную проверку статуса. Отмена сохраняет поведение соответствующего клиента.

Например, промах можно отличить от других ошибок вызова:

```kotlin
import dev.androidmock.core.engine.MockFailure
import dev.androidmock.okhttp.MockIOException
import okhttp3.OkHttpClient
import okhttp3.Request

fun executeMock(client: OkHttpClient, request: Request): String {
    try {
        return client.newCall(request).execute().use { response ->
            response.body?.string().orEmpty()
        }
    } catch (e: MockIOException) {
        if (e.failure == MockFailure.NoMatchingRule) {
            error("Add a mock rule for this request")
        }
        throw e
    }
}
```

В Ktor аналогично проверяется `KtorMockException.failure`. При ошибке повторной загрузки правил сохраните прежний движок и клиент: неудачная публикация их не меняет. При первом запуске ошибка конфигурации должна остановить создание клиента с неполным набором.

В проекте нет глобального перехвата, пропуска несовпавшего запроса в сеть, записи трафика и replay, потоковых мок-ответов, WebSocket/gRPC, шаблонов путей и семантического JSON-матчинга. KMP-публикация пока не настроена.

## Локальная разработка

Для сборки SDK нужны JDK 17 и Gradle Wrapper из репозитория. Версии плагинов и библиотек заданы в [Version Catalog](gradle/libs.versions.toml). Сборка и тесты запускаются на JVM.

```shell
./gradlew build
./gradlew publishToMavenLocal
```

Для проверки опубликованных артефактов объявите в приложении `mavenLocal` вместо репозитория GitHub Packages, оставив Maven Central для остальных зависимостей:

```kotlin
mavenLocal {
    content { includeGroup("io.github.avtobot22.androidmock") }
}
```

Используйте те же Maven-координаты. На коммите без релизного тега версия всех модулей - `0.1.0-SNAPSHOT`.

Для разработки из исходников держите SDK отдельным checkout. Если он лежит рядом с приложением, добавьте в `settings.gradle.kts` приложения:

```kotlin
includeBuild("../android-mock-server")
```

Gradle подставит проекты SDK по их Maven-координатам. Для этой схемы достаточно оставить Maven Central. Используйте Gradle, совместимый с [Wrapper SDK](gradle/wrapper/gradle-wrapper.properties).

## Публикация релиза

После слияния изменений в `main` поставьте на нужный коммит тег `vX.Y.Z` без ведущих нулей и отправьте его на GitHub. `X.Y.Z` станет версией всех четырёх артефактов. У релизного коммита должен быть один такой тег. Пример для версии `0.1.0`:

```shell
git tag -a v0.1.0 -m "Release 0.1.0"
git push origin v0.1.0
```

Workflow `Publish SDK` сначала собирает SDK и выполняет тесты, затем публикует JAR, sources JAR, POM и Gradle Module Metadata через `GITHUB_TOKEN`. Отдельный PAT для публикации из этого репозитория не требуется. После завершения проверьте версию каждого артефакта в GitHub Packages.
