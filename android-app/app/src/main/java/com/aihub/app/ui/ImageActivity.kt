package com.aihub.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.databinding.ActivityImageBinding
import kotlinx.coroutines.launch

class ImageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityImageBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityImageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Resim Üret"

        binding.btnGenerate.setOnClickListener {
            val prompt = binding.etPrompt.text.toString().trim()
            if (prompt.isEmpty()) {
                binding.tvResult.text = "Lütfen bir prompt girin"
                return@setOnClickListener
            }

            binding.progressBar.visibility = android.view.View.VISIBLE
            binding.tvResult.text = "Resim üretiliyor..."
            binding.ivImage.setImageDrawable(null)

            lifecycleScope.launch {
                try {
                    val result = ApiClient.generateImage(prompt)
                    val files = result.optJSONArray("files")
                    val item = files?.optJSONObject(0)
                    val encoded = item?.optString("data").orEmpty()
                    if (encoded.isNotBlank()) {
                        val bytes = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
                        val bitmap: Bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            ?: throw IllegalStateException("Oluşturulan görsel açılamadı.")
                        binding.ivImage.setImageBitmap(bitmap)
                        binding.tvResult.text = "✅ Resim oluşturuldu"
                    } else {
                        binding.tvResult.text = result.optString("error", "❌ Resim üretilemedi")
                    }
                } catch (e: Exception) {
                    binding.tvResult.text = "❌ Hata: ${e.message}"
                } finally {
                    binding.progressBar.visibility = android.view.View.GONE
                }
            }
        }
    }
}
