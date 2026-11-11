# MILE — лабораторная работа №1

Kotlin, Android Views/XML, Material Components, MVVM с разделением Presentation → Domain ← Data. Android 12+ (minSdk 31), стиль Dark Performance, слоган «Твой маршрут. Твои правила.».

Реализованы AndroidX SplashScreen и брендированный экран на 2,5 секунды; проверка сети через ConnectivityManager/NetworkCapabilities; No Connection с повторной попыткой и автоматическим продолжением; три слайда ViewPager2/FragmentStateAdapter с пропуском и сохранением завершения онбординга. Маршрутизация учитывает настоящую сессию Supabase SDK. Конечные экраны входа/регистрации и главной пока служат заглушками для следующей лабораторной.

Прочитаны AGENTS.md и страницы 50–59 методички в docs/. Бренд и слоган изменены согласно AGENTS.md. Figma недоступна, оформление выполнено по утверждённой дизайн-системе.

## Запуск

Нужны JDK 17, SDK Platform 35 и Build Tools 35.0.0. Используются Gradle 8.11.1, AGP 8.9.2, Kotlin 2.1.20. Укажите sdk.dir в local.properties и выполните:

```sh
./gradlew assembleDebug testDebugUnitTest lintDebug
```

Для Windows используйте gradlew.bat. APK: app/build/outputs/apk/debug/app-debug.apk.

Для Supabase задайте SUPABASE_URL и SUPABASE_KEY в local.properties либо переменных окружения сборки. Допустим только публичный publishable/anon key, не service_role. Без конфигурации приложение не имитирует авторизацию. Формы входа и регистрации, Google OAuth и документы относятся к ЛР №2.

## Проверка

Проверьте первый и повторный запуск, свайпы и кнопки онбординга, пропуск, отсутствие сети и повторную попытку, восстановление сети, поворот и небольшой экран. Флаг завершения сохраняется; страницу держит SavedStateHandle. Для повторной демонстрации первого запуска очистите данные только тестовой установки.

Добавлены 14 unit-тестов маршрутизации и состояния. Для исходной реализации ЛР №1 сборка, все 14 тестов и lint выполнены успешно в подготовленной временной Windows-среде с JDK 17/SDK 35. Визуальные сценарии на устройстве, Figma и реальная Supabase-сессия без настроек сервера не проверены.

Код расположен в app/src/main/java/com/example/mile/{presentation,domain,data}, ресурсы — в app/src/main/res. Сборочные артефакты и local.properties исключены из Git.
