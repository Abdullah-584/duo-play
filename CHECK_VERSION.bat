@echo off
echo DuoPlay version check — looking for AGP 9.1.1, compileSdk 36, Supabase BOM 3.8.0 and KSP in app\build.gradle.kts:
findstr /C:"auth-kt" /C:"bom:3.8.0" /C:"9.1.1" /C:"compileSdk = 36" /C:"ksp(" app\build.gradle.kts
echo.
echo Checking the fixed window theme in app\src\main\res\values\themes.xml:
findstr /C:"android:Theme.Material.NoActionBar" app\src\main\res\values\themes.xml
echo.
echo If you see gotrue-kt, 8.5.2, bom:3.0.2 or bom:3.9.0 above, this is the OLD folder. Delete it and extract the v1.7 zip fresh.
echo If you see auth-kt, bom:3.8.0, 9.1.1, compileSdk = 36 and ksp(, this is the FIXED v1.7 version.
pause
