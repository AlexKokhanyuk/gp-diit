# Subject Deletion Deadlock Lab

Spring Boot стенд для моделювання deadlock під час видалення сутності з великою кількістю пов'язаних таблиць.

Проект створений для дипломної роботи: він відтворює типову проблему видалення "клієнта" з production-системи, але використовує нейтральні назви таблиць і колонок. Основна мета - дослідити, як порядок DELETE, індекси, розмір транзакції та паралельні запити впливають на блокування у різних СУБД.

## Вимоги

- Java 17.
- Maven 3.8+.
- Docker Desktop, якщо запускаються контейнерні PostgreSQL, SQL Server або Oracle.

Після старту застосунок доступний тут:

```text
http://localhost:8080/
```

## Швидкий Запуск

Перейти в каталог проекту:

```bat
cd /d D:\home\Learn\gp-diit
```

Запустити один з готових сценаріїв:

```bat
run-h2.bat
run-mssql-docker.bat
run-postgresql-docker.bat
run-oracle-docker.bat
```

`H2` не потребує Docker. Інші три сценарії піднімають відповідний контейнер, чекають готовності БД і запускають застосунок з потрібним Spring profile. Структуру таблиць створює Flyway.

## Варіанти Запуску

| Сценарій | Команда | База даних | Призначення |
| --- | --- | --- | --- |
| H2 | `run-h2.bat` | локальна файлова H2 | швидка перевірка UI/API |
| SQL Server Docker | `run-mssql-docker.bat` | `localhost:14333`, база `deadlock_lab` | основний стенд для MS SQL deadlock |
| PostgreSQL Docker | `run-postgresql-docker.bat` | `localhost:15432`, база `deadlock_lab` | перевірка PostgreSQL |
| Oracle Docker | `run-oracle-docker.bat` | `localhost:1521/FREEPDB1`, схема `DEADLOCK_LAB` | перевірка Oracle |
| SQL Server real | `run-mssql-real.bat` | зовнішній SQL Server | запуск на підготовленій реальній БД |
| PostgreSQL real | `run-postgresql-real.bat` | зовнішній PostgreSQL | запуск на підготовленій реальній БД |
| Oracle real | `run-oracle-real.bat` | зовнішній Oracle | запуск на підготовленій реальній БД |

Ті самі режими доступні як Maven profiles, тому їх можна запускати з IDE:

```bat
mvn -Prun-h2 spring-boot:run
mvn -Prun-mssql-docker spring-boot:run
mvn -Prun-postgresql-docker spring-boot:run
mvn -Prun-oracle-docker spring-boot:run
mvn -Prun-mssql-real spring-boot:run
mvn -Prun-postgresql-real spring-boot:run
mvn -Prun-oracle-real spring-boot:run
```

## Web UI

Головна сторінка містить кілька робочих блоків.

**Seed Data** створює тестові дані.

- `Subjects` - кількість головних сутностей.
- `Fanout` - кількість пов'язаних записів на одну головну сутність у кожній дочірній групі.
- `Reset` - очистити поточні дані перед заповненням.
- `Deadlock preset` - встановлює параметри для більш щільного набору даних.

**Single Delete** виконує один запит:

```http
DELETE /lab/subjects/{id}
```

**Parallel Delete** приймає список ID і відправляє з браузера окремий DELETE-запит для кожного ID. Поле `Threads` задає кількість одночасних запитів з фронту.

Цей режим потрібен, щоб моделювати реальну ситуацію: користувач вибирає кілька об'єктів, а фронт відправляє кілька незалежних видалень майже одночасно.

**Database Snapshot** показує кількість основних сутностей, загальну кількість рядків і діапазон ID.

**Table Viewer** дозволяє переглянути вміст будь-якої таблиці зі стенду.

**Last Operation** показує результат останнього запуску.

**Raw Output** містить повну JSON-відповідь останньої операції.

## API

Створити тестові дані:

```http
POST /lab/seed?subjects=10&fanout=5&reset=true
```

Видалити одну сутність:

```http
DELETE /lab/subjects/{subjectId}
```

Отримати статистику:

```http
GET /lab/stats
```

Переглянути таблицю:

```http
GET /lab/table/{tableName}?limit=50
```

Отримати опис зв'язків:

```http
GET /lab/relationships
```

Технічний endpoint для серверного паралельного запуску також залишений у проекті:

```http
POST /lab/delete-parallel
```

У звичайному UI-сценарії він не використовується: фронт відправляє окремі DELETE-запити самостійно.

## Модель Даних

Головна таблиця:

```text
subjects
```

Основні групи залежностей:

- прямі дочірні таблиці головної сутності;
- користувачі та їхні дочірні записи;
- ключі та історія ключів;
- рахунки, ліміти, операції та журнали;
- документи та супутні таблиці;
- таблиці з підзапитами, які спеціально залишені для моделювання складних DELETE.

Назви таблиць нейтральні. Вони описують роль у моделі, а не копіюють production-схему.

## Міграції

Flyway-міграції розділені за СУБД:

```text
src/main/resources/db/migration/h2
src/main/resources/db/migration/mssql
src/main/resources/db/migration/oracle
src/main/resources/db/migration/postgresql
```

На старті застосунок сам застосовує міграції для активного profile.

## Docker-Бази

Контейнери описані в:

```text
docker-compose.yml
```

Порти:

| СУБД | Порт на хості | Користувач | База/схема |
| --- | ---: | --- | --- |
| PostgreSQL | `15432` | `deadlock_lab` | `deadlock_lab` |
| SQL Server | `14333` | `sa` | `deadlock_lab` |
| Oracle | `1521` | `DEADLOCK_LAB` | `DEADLOCK_LAB` |

PostgreSQL використовує порт `15432`, щоб не конфліктувати з локальним PostgreSQL на стандартному `5432`.

## Реальні Бази

Для запуску на зовнішніх БД використовуються профілі:

```text
mssql-real
postgresql-real
oracle-real
```

Параметри підключення лежать у відповідних `application-*.yml`. Перед запуском на реальній БД потрібно мати окрему тестову базу або схему для цього стенду. Production-схеми використовувати не потрібно.

## Корисні Команди

Зібрати проект:

```bat
build.bat
```

Скинути локальну H2-базу:

```bat
reset-h2.bat
```

Запустити без `.bat`:

```bat
mvn -Prun-h2 spring-boot:run
```

## Структура Коду

Основні класи:

```text
src/main/java/edu/diploma/deadlocklab/web/SubjectDeleteController.java
src/main/java/edu/diploma/deadlocklab/delete/SubjectDeleteService.java
src/main/java/edu/diploma/deadlocklab/seed/SeedService.java
src/main/java/edu/diploma/deadlocklab/stats/StatsService.java
src/main/java/edu/diploma/deadlocklab/bootstrap/DockerDatabaseBootstrap.java
```

Фронт:

```text
src/main/resources/static/index.html
```

Конфігурації:

```text
src/main/resources/application.yml
src/main/resources/application-h2.yml
src/main/resources/application-mssql.yml
src/main/resources/application-postgresql.yml
src/main/resources/application-oracle.yml
```

## Призначення Стенду

Стенд дозволяє перевіряти:

- які таблиці створюють найбільший ризик блокувань;
- як впливають відсутні або неправильні індекси;
- як змінюється поведінка при паралельному видаленні;
- чим відрізняються H2, PostgreSQL, SQL Server і Oracle;
- чи зменшує проблему впорядкування DELETE-запитів;
- чи потрібна черга, окремий endpoint або інша стратегія серіалізації видалень.

H2 підходить для швидкої функціональної перевірки. Для реального дослідження deadlock потрібно запускати SQL Server, PostgreSQL або Oracle.

## Запуск FourDbExperiment

Клас edu.diploma.deadlocklab.experiment.FourDbExperiment входить до src/main/java/edu/diploma/deadlocklab/experiment/FourDbExperiment.java. Він запускає Spring Boot без HTTP-сервера, викликає серверний пакетний виконавець і автоматично проводить фіксовані та адаптивні серії. Для кожного профілю виконуйте окрему команду.

### Вимоги та збірка

Потрібні JDK 17 або новіший, Maven 3.6.3 або новіший та доступ до Maven-репозиторіїв під час першої збірки. Перевірте java -version і mvn -version. Для зовнішніх СУБД потрібні Docker Desktop із Compose або БД на адресах нижче. H2 працює в пам’яті.

Команди PowerShell виконуйте з кореня проєкту.

~~~powershell
Set-Location 'D:\home\Learn\gp-diit'
mvn -B package
~~~

### Довідка та H2

Для запуску через BAT з PowerShell використовуйте такі команди.

~~~powershell
.\run-four-db-experiment.bat --help
.\run-four-db-experiment.bat
.\run-four-db-experiment.bat h2 results/h2-01
~~~

Без аргументів сценарій запускає H2 та формує префікс результатів із випадковим суфіксом. Перший аргумент обирає h2, mssql, postgresql або oracle. Другий задає префікс вихідних файлів, який можна взяти в подвійні лапки для шляху з пробілами. Сценарій встановлює Java через scripts/set-java.bat, компілює проєкт і запускає FourDbExperiment. Зовнішня СУБД має працювати, а змінні середовища мають бути задані за інструкціями нижче.

Для зовнішніх СУБД після підготовки підключення відповідну команду Maven можна замінити на BAT.

~~~powershell
.\run-four-db-experiment.bat mssql results/mssql-01
.\run-four-db-experiment.bat postgresql results/postgresql-01
.\run-four-db-experiment.bat oracle results/oracle-01
~~~

~~~powershell
mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=--help"
mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=h2 results/h2-01"
~~~

Каталог результатів створюється автоматично. Для повтору задайте новий префікс, наприклад results/h2-02. Наявні файли результатів спричиняють відмову запуску.

### SQL Server

Підніміть сервіс і дочекайтеся готовності СУБД приймати підключення. Обліковому запису потрібні права створення та видалення тимчасової бази.

~~~powershell
docker compose up -d mssql
docker compose logs --tail 50 mssql
$env:LAB_USER = 'sa'
$env:LAB_PASS = 'Your_strong_password_123'
mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=mssql results/mssql-01"
~~~

Адреса підключення localhost:14333. Програма створює окрему базу gp_exp_*, виконує міграції та досліди й видаляє базу в блоці завершення.

### PostgreSQL

Потрібні база deadlock_lab і права створення схеми в ній.

~~~powershell
docker compose up -d postgres
docker compose exec postgres pg_isready -U deadlock_lab -d deadlock_lab
$env:LAB_USER = 'deadlock_lab'
$env:LAB_PASS = 'deadlock_lab'
mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=postgresql results/postgresql-01"
~~~

Адреса підключення localhost:15432/deadlock_lab. Програма створює схему gp_exp_* і видаляє її з усіма об’єктами в блоці завершення.

### Oracle

Потрібен доступ SYSTEM із правами створення користувача, видачі прав і видалення користувача.

~~~powershell
docker compose up -d oracle
docker compose logs --tail 50 oracle
$env:LAB_ADMIN_PASS = 'oracle'
mvn -q exec:java "-Dexec.mainClass=edu.diploma.deadlocklab.experiment.FourDbExperiment" "-Dexec.args=oracle results/oracle-01"
~~~

Дочекайтеся повідомлення про готовність Oracle. Адреса localhost:1521/FREEPDB1. Програма створює користувача gp_exp_* з випадковим паролем, квотою 100 MiB у USERS і правами CREATE SESSION та CREATE TABLE. Після досліду користувач видаляється разом з об’єктами.

Паролі в прикладах відповідають локальному docker-compose.yml. Для вже створених volumes використовуйте фактичні паролі. Адреси цього виконавця задано в main класу FourDbExperiment. Для інших адрес змініть їх у коді та повторіть збірку. Виконавець приймає профілі h2, mssql, postgresql та oracle.

### Протокол і результати

Для кожної СУБД виконується 336 вимірюваних видалень у фіксованих режимах і 96 в адаптивних, разом 432. Додатково є 112 прогрівальних видалень і 24 діагностичні транзакції. Фіксовані режими порівнюють ліміти 1, 2, 4, 8, пряме SQL-видалення рахунків, Java-серіалізацію та додатковий індекс.

Адаптивна частина має дві серії по шість пакетів по вісім операцій. Стартовий ліміт кожної серії дорівнює 8. Після пакета з deadlock ліміт зменшується вдвічі до мінімуму 1. Після двох пакетів без deadlock ліміт подвоюється до максимуму 8. Зміна діє для наступного пакета. Невдалі видалення автоматично не повторюються. Fanout чергується між 4 і 24.

Перед кожним пакетом відновлюються контрольні дані. Після нього перевіряються залишені ID і кількість рядків. Результати класифікуються за текстом помилки — deadlock/ORA-00060, timeout або other. Пакет без розпізнаного deadlock може містити інші помилки.

За префікса results/h2-01 створюються такі файли.

| Файл | Вміст |
|---|---|
| results/h2-01-work.csv | Профіль, режим, fanout, пакет rep, серія chain, ліміт slots, ID, результат, тривалість і стан даних |
| results/h2-01-probe.csv | Діагностичні транзакції з SQLSTATE та кодом помилки JDBC |
| results/h2-01-meta.txt | Назва і версія СУБД, кількість таблиць, рівень ізоляції та версія Java |

Адаптивні рядки мають mode=adaptive. Для групування за пакетами використовуйте db, chain, rep. Поле slots містить застосований ліміт. batch_ms повторюється в рядках одного пакета. Прогрівальні пакети не записуються в work.csv.

Після повернення команди перевірте $LASTEXITCODE, який має дорівнювати 0. У разі помилки збережіть вивід консолі. Часткові CSV можуть залишитися на диску, тому для повтору задайте новий префікс. Після аварійного припинення процесу перевірте, чи залишилася тимчасова база, схема або користувач gp_exp_*.

Цей запуск відтворює дослідження з підрозділу 3.11 звіту. Вебінтерфейс запускається командами з інших розділів README та задає фіксовану кількість одночасних запитів через Threads.
