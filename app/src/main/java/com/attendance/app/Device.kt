package com.attendance.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.os.Handler
import android.os.Looper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

object Bio {
    fun auth(a: FragmentActivity, onOk: () -> Unit, onFail: () -> Unit) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("تأكيد البصمة")
            .setNegativeButtonText("إلغاء")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()
        BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(code: Int, msg: CharSequence) = onFail()
        }).authenticate(info)
    }
}

object Selfie {
    /** يلتقط صورة بالكاميرا الأمامية بدون معاينة ويرجع مسار الملف (أو null عند الفشل) */
    suspend fun capture(a: FragmentActivity): String? = suspendCoroutine { cont ->
        val future = ProcessCameraProvider.getInstance(a)
        future.addListener({
            try {
                val provider = future.get()
                val ic = ImageCapture.Builder().build()
                provider.unbindAll()
                provider.bindToLifecycle(a, CameraSelector.DEFAULT_FRONT_CAMERA, ic)
                val dir = File(a.filesDir, "selfies").apply { mkdirs() }
                val file = File(dir, "${System.currentTimeMillis()}.jpg")
                // مهلة قصيرة ليضبط الإضاءة قبل الالتقاط
                Handler(Looper.getMainLooper()).postDelayed({
                    ic.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(a),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(o: ImageCapture.OutputFileResults) { provider.unbindAll(); cont.resume(file.absolutePath) }
                            override fun onError(e: ImageCaptureException) { provider.unbindAll(); cont.resume(null) }
                        })
                }, 800)
            } catch (e: Exception) { cont.resume(null) }
        }, ContextCompat.getMainExecutor(a))
    }

    fun load(path: String): Bitmap? {
        val b = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 2 }) ?: return null
        val deg = when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
            6 -> 90f; 3 -> 180f; 8 -> 270f; else -> 0f
        }
        return if (deg == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg) }, true)
    }
}
