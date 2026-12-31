# obs-loan-service

Кредитний backend на Java 25, Spring Boot 4.0.11, Spring Data JPA, PostgreSQL та Flyway. Доменні об'єкти не залежать від Spring або JPA; застосунок працює через порти сховищ, документів та банківської інтеграції.

Реалізовано пропозиції банків, створення й перегляд заявок, прогнозний графік погашення, генерацію документів за типом кредиту, CMS-підпис через наявний `obs-esign-service`, перевірку доказів підпису і надійне надсилання заявок банку. Чинні договори мають окремий авторитетний банківський графік і календар зі станами `SCHEDULED`, `OVERDUE`, `PAID`.

Кредитні рахунки належать **obs-account-service**. Loan зберігає лише `accountId` та роль у договорі; IBAN, баланси, реквізити та життєвий цикл рахунків не дублюються.

## Збірка і запуск

Для запуску потрібен SunJSSE з `X25519MLKEM768` (перевірено на Temurin 25.0.5.1). [Спільна політика TLS 1.3](../obs-tls/README.md) забороняє класичний обмін ключами. Перед прямим викликом Maven виконайте `mvn -f ../obs-tls/pom.xml install`.

```sh
mvn verify
mvn spring-boot:run
```

Java 25 та Maven потрібні локально. `mvn verify` використовує ізольовану H2 у PostgreSQL mode для інтеграційних тестів, запускає міграції та перевіряє JPA mapping. Для тієї самої перевірки на окремій реальній PostgreSQL БД:

```sh
mvn verify -Dspring.datasource.url=jdbc:postgresql://localhost:5432/loan_test -Dspring.datasource.username=loan_test -Dspring.datasource.password=local-test-password
```

У тестовій БД таблиці очищуються тестами. Для робочого запуску задайте змінні з `.env.example`; Spring не читає цей файл автоматично — експортуйте значення або передайте їх через середовище процесу. Міграції створюють схему `loan`, Hibernate виконує лише `validate`.

## Конфігурація

| Змінні | Призначення |
| --- | --- |
| `LOAN_DB_URL`, `LOAN_DB_USERNAME`, `LOAN_DB_PASSWORD` | PostgreSQL |
| `LOAN_PORT` | HTTPS порт, стандартно 8080; для локального gateway можна 18098 |
| `LOAN_TLS_CERTIFICATE`, `LOAN_TLS_PRIVATE_KEY`, `LOAN_TLS_CA` | PEM для HTTPS listener та довіри клієнтським сертифікатам |
| `LOAN_BANK_WORKLOADS` | Дозволені URI SAN SPIFFE ідентичності банківського адаптера через кому |
| `LOAN_AUTH_TARGET`, `LOAN_ACCESS_TARGET` | gRPC адреси Auth та Corporate Access |
| `LOAN_DEPENDENCY_CERTIFICATE`, `LOAN_DEPENDENCY_PRIVATE_KEY`, `LOAN_DEPENDENCY_CA` | PEM клієнтської mTLS ідентичності Loan для Auth/Access/Accounts/Documents; приватний ключ PKCS#8 без пароля |
| `LOAN_ACCOUNTS_URL`, `LOAN_DOCUMENTS_URL` | HTTPS origins без path/query |
| `LOAN_BANK_URL` | HTTPS origin адаптера кредитних заявок банку |
| `LOAN_BANK_CERTIFICATE`, `LOAN_BANK_PRIVATE_KEY`, `LOAN_BANK_CA` | Окрема mTLS конфігурація банківського каналу |
| `LOAN_ACCESS_DEADLINE_MS` | gRPC deadline, стандартно 1500 мс |

Неповна TLS конфігурація не приймається. Повністю неналаштований залежний сервіс повертає 503 під час операції; локального обходу Auth або підпису немає. HTTPS ввімкнено стандартно. HTTP `LOAN_TLS_ENABLED=false` придатне для ізольованих тестів; внутрішні банківські маршрути все одно вимагають перевірений TLS-сертифікат.

Публічні запити несуть `Authorization: Bearer <corporate-context-token>`; tenant/user беруться з Auth, а не з JSON або заголовків ідентичності. Access повторно перевіряє членство та resource overrides. Внутрішні маршрути `/internal/v1/loan-offers/**` і `/internal/v1/loan-agreements/**` доступні лише за дозволеним клієнтським TLS-сертифікатом. Health: `/actuator/health`.

Міграція `V7__loan_permissions.sql` у Corporate Access додає `LOANS_READ/READ`, `LOANS_CREATE/CREATE`, `LOANS_SIGN/APPROVE`, `LOANS_SUBMIT/SEND`. Підписант поточної реалізації — заявник, зафіксований у заявці. Він повинен мати також `DOCUMENTS_CREATE/CREATE` в Esign. Стандартний OWNER має необхідні права; для інших ролей права задаються політикою компанії.

## API та межі

Див. [API](docs/api.md), [порівняння з процесором та архітектуру](docs/architecture.md). Gateway публікує `/api/v1/loans/**` у client audience; `GATEWAY_LOAN_URI` задає upstream. Внутрішній API документів і банківські імпорти через gateway не публікуються.

Реальні адреси/сертифікати банку та approved шаблони не були надані. Вбудовані шаблони — українські HTML-заяви трьох типів; вони не підміняють остаточний кредитний договір. Банк підключається через описаний HTTP-порт адаптера. Реальних банківських заявок під час тестів не надсилалось.
