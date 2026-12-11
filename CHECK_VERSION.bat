@echo off
echo DuoPlay version check — looking for AGP 8.5.2, compileSdk 34 and Supabase BOM 3.0.2 in app\build.gradle.kts:
findstr /C:"auth-kt" /C:"bom:3.0.2" /C:"8.5.2" /C:"compileSdk = 34" app\build.gradle.kts
echo.
echo Checking the fixed window theme in app\src\main\res\values\themes.xml:
findstr /C:"android:Theme.Material.NoActionBar" app\src\main\res\values\themes.xml
echo.
echo If you see gotrue-kt, 9.1.1, bom:3.9.0 or bom:3.1.4 above, this is the OLD folder. Delete it and extract the v1.5 zip fresh.
echo If you see auth-kt, bom:3.0.2, 8.5.2, compileSdk = 34 and android:Theme.Material.NoActionBar, this is the FIXED v1.5 version.
pause
