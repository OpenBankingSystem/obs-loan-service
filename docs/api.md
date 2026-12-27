# API кредитів

Усі customer routes починаються з `/api/v1/loans`; потрібен corporate Bearer token. Помилки мають JSON `{ "code": "STABLE_CODE" }`. UUID клієнта і користувача не приймаються як параметри customer API.

| Метод і шлях | Поведінка |
| --- | --- |
| GET `/offers?page=0&size=20` | Доступні активні пропозиції на поточну дату; `items/page/size/totalElements/totalPages` |
| GET `/offers/{id}` | Умови та template пропозиції |
| POST `/offers/{id}/schedule-preview` | LoanTerms → прогноз PaymentSchedule |
| POST `/applications` | Створення заявки; обов'язковий `Idempotency-Key`, 201 |
| GET `/applications?page=0&size=20` | Заявки поточного клієнта |
| GET `/applications/{id}` | Заявка з незмінними умовами і станом |
| GET `/applications/{id}/schedule` | Прогноз платежів заявки |
| POST `/applications/{id}/documents` | Ідемпотентна генерація документа відповідно до типу позики |
| GET `/applications/{id}/documents/{documentId}/content` | Точні UTF-8 HTML bytes як attachment |
| POST `/applications/{id}/documents/{documentId}/signing-requests` | Повертає signingRequestId, signingHash, signingContentBase64 |
| POST `/applications/{id}/documents/{documentId}/signatures` | `{keyId,signatureBase64}` та `Idempotency-Key`; CMS передається Esign |
| POST `/applications/{id}/documents/{documentId}/confirm-signature` | Отримати перевірені докази, якщо підпис виконано напряму в Esign |
| POST `/applications/{id}/submit` | Повторна перевірка підпису/рахунку та атомарне enqueue; 202, SUBMISSION_PENDING |
| GET `/agreements?page=0&size=20` | Чинні/закриті договори банку |
| GET `/agreements/{id}` | Договір з accountId/role та банківським графіком |
| GET `/agreements/{id}/schedule` | Авторитетні банківські installments |
| GET `/calendar?from=2026-11-01&to=2026-11-30&agreementId=...` | Календар, paid/remaining і стан кожного платежу; agreementId необов'язковий |

`page >= 0`, `size 1..100`. Дати ISO `yyyy-MM-dd`, timestamps ISO Instant. Суми BigDecimal у major currency units; ставка `18` означає 18% річних.

## Приклад створення

```json
{
  "offerId": "0199beef-0000-7000-8000-000000000001",
  "repaymentAccountId": "0199beef-0000-7000-8000-000000000002",
  "terms": {
    "principal": 100000.00,
    "currency": "UAH",
    "termMonths": 12,
    "annualInterestRate": 18,
    "repaymentType": "ANNUITY",
    "firstPaymentDate": "2026-11-30"
  }
}
```

Rate/currency/repaymentType мають відповідати пропозиції; amount/term — її межам. CURRENT repayment account перевіряється в Accounts за власником, валютою та ACTIVE станом. При submit перевірка повторюється. Позикові рахунки читаються з Accounts; закритий або заблокований LOAN account доступний для історичного перегляду. TRANSIT для OVERDRAFT є CURRENT account.

Послідовність UI: прочитати пропозицію → preview → створити заявку → documents → signing-requests → підписати отримані signingContentBase64 bytes → signatures → submit → читати статус до SUBMITTED. SUBMITTED означає отриманий bank receipt, не схвалення кредиту.

## Банківський вхідний API

TLS URI SAN повинен входити в `LOAN_BANK_WORKLOADS`. Public gateway ці маршрути не публікує.

`PUT /internal/v1/loan-offers/{id}` приймає LoanOffer:

```json
{
  "id":"0199beef-0000-7000-8000-000000000001",
  "bankCode":"BANK", "name":"Кредит для бізнесу", "loanType":"TERM_LOAN", "currency":"UAH",
  "minAmount":1000.00, "maxAmount":1000000.00,
  "minTermMonths":1, "maxTermMonths":60,
  "annualInterestRate":18, "repaymentType":"ANNUITY",
  "documentTemplateCode":"TERM_LOAN_APPLICATION", "documentTemplateVersion":"1",
  "active":true, "validFrom":"2026-10-01", "validUntil":null
}
```

Типи: TERM_LOAN, CREDIT_LINE, OVERDRAFT; template codes відповідно TERM_LOAN_APPLICATION, CREDIT_LINE_APPLICATION, OVERDRAFT_APPLICATION. Зараз registry підтримує version 1.

`PUT /internal/v1/loan-agreements/{id}` приймає LoanAgreement: id,clientId,providerCode,externalLoanId,agreementNumber,loanType,currency,status ACTIVE/CLOSED,bankRevision,accounts,installments,syncedAt. Кожен account — `{accountId,role}`; ролі TRANSIT, PRINCIPAL_DUE, INTEREST_DUE, PRINCIPAL_OVERDUE, INTEREST_OVERDUE. Installment — `{number,dueDate,principal,interest,fees,paidAmount}`. Спочатку адаптер реєструє повні рахунки в Accounts і передає сюди отримані ID. Identity договору незмінна; stale revision або інші bytes на тій самій revision дають 409. Для точного replay зберігайте також початковий syncedAt.

## Вихідний bank API

`POST {LOAN_BANK_URL}/api/v1/loan-applications`, `Idempotency-Key: <application UUID>`, JSON:

```text
{
  schema: "obs-loan-application-v1",
  application: <frozen signed application>,
  queuedAt: <Instant>,
  documents: [{ document: <verified DocumentView with authorizationEvidence>, contentBase64: <exact HTML> }]
}
```

Успіх — 2xx та `{ "reference": "bank-reference" }`, не більше 200 символів. Timeout/помилковий HTTP/невірний receipt залишають job на повторну доставку. Адаптер повинен дедуплікувати application UUID, перевіряти докази/відповідність умов і повертати той самий reference після втрати відповіді. Для специфічного API АБС реалізується цей адаптер, не змінюється домен Loan.

## Documents та Esign

Loan звертається до `obs-document-service` через mTLS `/internal/v1/documents`; tenant/app/revision/hash/template перевіряються на кожній відповіді. Заявка immutable, applicationRevision документа = 1; technical JPA version — окреме поняття.

Document workload потрібен у Esign `ESIGN_DOCUMENT_OWNERS`, `ESIGN_DELEGATED_CALLERS` та `ESIGN_EVIDENCE_READERS`. Використовуються наявні RPC RegisterDocument, AddSignature, ReadAuthorization. Test-signing evidence не приймається. Документ чинний 24 години; створення нової заявки дає нові bytes та signing request.
