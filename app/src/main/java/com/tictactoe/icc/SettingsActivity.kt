package com.tictactoe.icc

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.ListPopupWindow
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.lifecycle.lifecycleScope
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.launch
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.ValueEventListener
import com.tictactoe.icc.databinding.ActivitySettingsBinding

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val PREFS_NAME = "tictactoe_prefs"
    private val PREF_VIBRATION = "vibration_enabled"
    private val PREF_DIFFICULTY = "difficulty_level"
    private var profileRef: DatabaseReference? = null
    private var profileListener: ValueEventListener? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        setupSettings()
    }

    override fun onStart() {
        super.onStart()
        bindAccount()
    }

    override fun onStop() {
        profileListener?.let { listener -> profileRef?.removeEventListener(listener) }
        profileListener = null
        profileRef = null
        super.onStop()
    }

    private fun setupSettings() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // Difficulty
        val currentDifficulty = prefs.getString(PREF_DIFFICULTY, getString(R.string.easy))
        binding.tvDifficultyValue.text = currentDifficulty
        binding.rowDifficulty.setOnClickListener { showDifficultyDropdown() }

        // Vibration
        val vibrationEnabled = prefs.getBoolean(PREF_VIBRATION, true)
        binding.switchVibration.isChecked = vibrationEnabled
        binding.switchVibration.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(PREF_VIBRATION, isChecked).apply()
            UserProfileRepository.updateSetting(
                FirebaseAuth.getInstance().currentUser?.uid,
                "vibration",
                isChecked
            )
        }

        binding.btnSignOut.setOnClickListener {
            FirebaseAuth.getInstance().signOut()
            UserProfileRepository.clearCachedProfile(this)
            // Also clear Credential Manager state so the account picker shows again next time.
            lifecycleScope.launch {
                try {
                    CredentialManager.create(this@SettingsActivity)
                        .clearCredentialState(ClearCredentialStateRequest())
                } catch (_: Exception) {
                }
            }
            startActivity(Intent(this, LoginActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            })
            finish()
        }

        // No Ads
        binding.rowNoAds.setOnClickListener {
            showToast("No Ads feature coming soon!")
        }

        // Rating App
        binding.rowRating.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                showToast("Play Store not found")
            }
        }

        // Feedback
        binding.rowFeedback.setOnClickListener {
            val intent = Intent(Intent.ACTION_SENDTO).apply {
                data = Uri.parse("mailto:")
                putExtra(Intent.EXTRA_EMAIL, arrayOf("indiacybercafe.com@gmail.com"))
                putExtra(Intent.EXTRA_SUBJECT, "Tic Tac Toe Feedback")
            }
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                showToast("Email app not found")
            }
        }

        // Privacy
        binding.rowPrivacy.setOnClickListener {
            startActivity(Intent(this, PrivacyActivity::class.java))
        }

        // Barcode
        binding.rowBarcode.setOnClickListener {
            startActivity(Intent(this, BarcodeActivity::class.java))
        }

        // WhatsApp
        binding.btnWhatsApp.setOnClickListener {
            startActivity(Intent(this, ComingSoonActivity::class.java))
        }
        
        binding.btnWhatsApp.setOnLongClickListener {
            showSupportCodeDialog()
            true
        }
    }

    private fun bindAccount() {
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
            return
        }

        val fallbackProfile = UserProfile(
            uid = user.uid,
            name = user.displayName.orEmpty(),
            email = user.email.orEmpty(),
            photoUrl = user.photoUrl?.toString().orEmpty()
        )
        showProfile(UserProfileRepository.cachedProfile(this, user.uid) ?: fallbackProfile)

        profileRef = UserProfileRepository.userReference(user.uid)
        profileListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                try {
                    snapshot.getValue(UserProfile::class.java)?.let {
                        UserProfileRepository.cacheProfile(this@SettingsActivity, it)
                        showProfile(it)
                    }
                } catch (exception: Exception) {
                    android.util.Log.e("SettingsActivity", "Unable to read profile", exception)
                }
                UserProfileRepository.applyRemoteSettings(this@SettingsActivity, snapshot)
                applySettingsToViews()
            }

            override fun onCancelled(error: DatabaseError) = Unit
        }.also { profileRef?.addValueEventListener(it) }
    }

    private fun showProfile(profile: UserProfile) {
        binding.tvAccountName.text = profile.name.ifBlank { getString(R.string.app_name) }
        binding.tvAccountEmail.text = profile.email
    }

    private fun applySettingsToViews() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        binding.tvDifficultyValue.text = prefs.getString(PREF_DIFFICULTY, getString(R.string.easy))
        val vibrationEnabled = prefs.getBoolean(PREF_VIBRATION, true)
        if (binding.switchVibration.isChecked != vibrationEnabled) {
            binding.switchVibration.isChecked = vibrationEnabled
        }
    }

    private fun showSupportCodeDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_confirm, null)
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        val tvTitle = dialogView.findViewById<android.widget.TextView>(R.id.tvConfirmTitle)
        val tvMessage = dialogView.findViewById<android.widget.TextView>(R.id.tvConfirmMessage)
        val btnCancel = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnCancel)
        val btnConfirm = dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btnConfirm)

        tvTitle.text = "Enter Support Code"
        tvMessage.visibility = android.view.View.GONE

        val container = android.widget.FrameLayout(this)
        val params = android.widget.FrameLayout.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.setMargins(60, 20, 60, 20)
        val input = com.google.android.material.textfield.TextInputEditText(this)
        input.layoutParams = params
        input.hint = "Enter code"
        input.inputType = android.text.InputType.TYPE_CLASS_NUMBER
        container.addView(input)

        val parent = tvTitle.parent as android.widget.LinearLayout
        val index = parent.indexOfChild(tvMessage)
        parent.addView(container, index)

        btnCancel.text = "Cancel"
        btnCancel.setOnClickListener { dialog.dismiss() }

        btnConfirm.text = "Enter"
        btnConfirm.setOnClickListener {
            val code = input.text.toString()
            if (code == "1226" || code == "4838") {
                val intent = Intent(this, SupportChatActivity::class.java)
                intent.putExtra("CHAT_ROLE", if (code == "1226") "ADMIN" else "USER")
                intent.putExtra("CHAT_CODE", code)
                startActivity(intent)
                dialog.dismiss()
            } else {
                showToast("Invalid code")
            }
        }

        dialog.show()
    }

    private fun showDifficultyDropdown() {
        val levels = arrayOf(
            getString(R.string.easy),
            getString(R.string.random),
            getString(R.string.medium),
            getString(R.string.hard),
            getString(R.string.impossible)
        )
        
        val listPopupWindow = ListPopupWindow(this)
        listPopupWindow.setAdapter(ArrayAdapter(this, R.layout.item_dropdown, levels))
        listPopupWindow.anchorView = binding.tvDifficultyValue
        listPopupWindow.width = 550
        listPopupWindow.height = ListPopupWindow.WRAP_CONTENT
        listPopupWindow.verticalOffset = 10
        listPopupWindow.horizontalOffset = -400
        listPopupWindow.setBackgroundDrawable(androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_dropdown))
        listPopupWindow.isModal = true
        
        listPopupWindow.setOnItemClickListener { _, _, position, _ ->
            val selectedLevel = levels[position]
            binding.tvDifficultyValue.text = selectedLevel
            getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_DIFFICULTY, selectedLevel)
                .apply()
            UserProfileRepository.updateSetting(
                FirebaseAuth.getInstance().currentUser?.uid,
                "difficulty",
                selectedLevel
            )
            listPopupWindow.dismiss()
        }
        
        listPopupWindow.show()
    }

    private fun showToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}