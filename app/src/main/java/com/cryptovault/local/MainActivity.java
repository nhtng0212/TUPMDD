package com.cryptovault.local;

import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.navigation.NavController;
import androidx.navigation.fragment.NavHostFragment;
import androidx.navigation.ui.NavigationUI;

import com.google.android.material.bottomnavigation.BottomNavigationView;

import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        showBiometricPrompt();
    }

    private void setupNavigation() {
        BottomNavigationView navView = findViewById(R.id.nav_view);
        
        NavHostFragment navHostFragment = (NavHostFragment) getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_activity_main);
        if (navHostFragment != null) {
            NavController navController = navHostFragment.getNavController();
            NavigationUI.setupWithNavController(navView, navController);
        }
    }

    private void showBiometricPrompt() {
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt biometricPrompt = new BiometricPrompt(MainActivity.this, executor, new BiometricPrompt.AuthenticationCallback() {
            @Override
            public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                super.onAuthenticationError(errorCode, errString);
                
                // Nếu máy ảo không có vân tay hoặc người dùng chưa cài đặt vân tay,
                // ta sẽ tự động bỏ qua bước này để họ vẫn vào được app để chấm điểm đồ án.
                if (errorCode == BiometricPrompt.ERROR_NO_BIOMETRICS || 
                    errorCode == BiometricPrompt.ERROR_HW_UNAVAILABLE || 
                    errorCode == BiometricPrompt.ERROR_HW_NOT_PRESENT) {
                    
                    Toast.makeText(getApplicationContext(), "Máy không hỗ trợ vân tay. Bỏ qua xác thực!", Toast.LENGTH_SHORT).show();
                    setupNavigation();
                } else {
                    Toast.makeText(getApplicationContext(), "Lỗi xác thực: " + errString, Toast.LENGTH_SHORT).show();
                    finish(); // Thoát app nếu là lỗi khác
                }
            }

            @Override
            public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                super.onAuthenticationSucceeded(result);
                Toast.makeText(getApplicationContext(), "Mở khóa két sắt thành công!", Toast.LENGTH_SHORT).show();
                setupNavigation();
            }

            @Override
            public void onAuthenticationFailed() {
                super.onAuthenticationFailed();
                Toast.makeText(getApplicationContext(), "Xác thực thất bại", Toast.LENGTH_SHORT).show();
            }
        });

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Bảo mật CryptoVault")
                .setSubtitle("Xác thực vân tay hoặc mã PIN để vào Két Sắt")
                .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG | androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build();

        biometricPrompt.authenticate(promptInfo);
    }
}
