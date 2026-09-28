package com.kas.pulse.ui.profile

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kas.pulse.R
import com.kas.pulse.data.model.UserProfile
import com.kas.pulse.data.prefs.UserPreferences
import com.kas.pulse.databinding.ActivityProfileBinding

/**
 * Анкета профиля. Открывается ТОЛЬКО из настроек (⚙).
 */
class ProfileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfileBinding
    private lateinit var prefs: UserPreferences

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProfileBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = UserPreferences(this)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = "Профиль"

        setupGenderSpinner()
        loadCurrentProfile()
        setupSaveButton()
    }

    private fun setupGenderSpinner() {
        val genders = listOf("Мужской", "Женский")
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, genders)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        binding.spinnerGender.adapter = adapter
    }

    private fun loadCurrentProfile() {
        val p = prefs.loadProfile()
        binding.etAge.setText(p.age.toString())
        binding.etWeight.setText(p.weightKg.toString())
        binding.etHeight.setText(p.heightCm.toString())
        binding.etVo2max.setText(p.vo2max.toString())
        binding.etSleepFrom.setText(p.sleepFromHour.toString())
        binding.etSleepTo.setText(p.sleepToHour.toString())
        binding.spinnerGender.setSelection(
            if (p.gender == UserProfile.Gender.MALE) 0 else 1
        )
    }

    private fun setupSaveButton() {
        binding.btnSave.setOnClickListener {
            val age = binding.etAge.text.toString().toIntOrNull()
            val weight = binding.etWeight.text.toString().toFloatOrNull()
            val height = binding.etHeight.text.toString().toIntOrNull()
            val vo2max = binding.etVo2max.text.toString().toFloatOrNull()
            val sleepFrom = binding.etSleepFrom.text.toString().toIntOrNull()
            val sleepTo = binding.etSleepTo.text.toString().toIntOrNull()

            if (age == null || age !in 10..120) {
                binding.tilAge.error = "Укажите возраст (10–120)"; return@setOnClickListener
            }
            if (weight == null || weight !in 30f..300f) {
                binding.tilWeight.error = "Укажите вес (30–300 кг)"; return@setOnClickListener
            }
            if (height == null || height !in 100..250) {
                binding.tilHeight.error = "Укажите рост (100–250 см)"; return@setOnClickListener
            }
            if (vo2max == null || vo2max !in 15f..90f) {
                binding.tilVo2max.error = "VO₂max должен быть 15–90"; return@setOnClickListener
            }
            if (sleepFrom == null || sleepFrom !in 0..23) {
                binding.tilSleepFrom.error = "Час 0–23"; return@setOnClickListener
            }
            if (sleepTo == null || sleepTo !in 0..23 || sleepTo == sleepFrom) {
                binding.tilSleepTo.error = "Час 0–23, отличный от «с»"; return@setOnClickListener
            }

            // Clear errors
            binding.tilAge.error = null
            binding.tilWeight.error = null
            binding.tilHeight.error = null
            binding.tilVo2max.error = null
            binding.tilSleepFrom.error = null
            binding.tilSleepTo.error = null

            val gender = if (binding.spinnerGender.selectedItemPosition == 0)
                UserProfile.Gender.MALE else UserProfile.Gender.FEMALE

            val profile = UserProfile(
                age = age,
                weightKg = weight,
                heightCm = height,
                gender = gender,
                vo2max = vo2max,
                sleepFromHour = sleepFrom,
                sleepToHour = sleepTo
            )
            prefs.saveProfile(profile)
            Toast.makeText(this, "Профиль сохранён", Toast.LENGTH_SHORT).show()
            setResult(RESULT_OK)
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
