package com.tictactoe.icc

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.tictactoe.icc.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val credentialManager by lazy { CredentialManager.create(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.loginRoot) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(systemBars.left + 24, systemBars.top + 24, systemBars.right + 24, systemBars.bottom + 24)
            insets
        }

        binding.btnContinueGoogle.setOnClickListener { continueWithGoogle() }

        auth.currentUser?.let {
            UserProfileRepository.saveFromFirebaseUser(this, it)
            openMain()
        }
    }

    private fun continueWithGoogle() {
        val webClientIdResource = resources.getIdentifier("default_web_client_id", "string", packageName)
        val webClientId = webClientIdResource.takeIf { it != 0 }?.let(::getString)
        if (webClientId.isNullOrBlank()) {
            showError(getString(R.string.google_sign_in_not_configured))
            return
        }

        setLoading(true)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        lifecycleScope.launch {
            try {
                val result = credentialManager.getCredential(this@LoginActivity, request)
                val credential = result.credential
                if (credential !is CustomCredential ||
                    credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    showError(getString(R.string.google_sign_in_failed))
                    return@launch
                }

                val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
                auth.signInWithCredential(firebaseCredential)
                    .addOnCompleteListener(this@LoginActivity) { task ->
                        val user = task.result?.user
                        if (task.isSuccessful && user != null) {
                            UserProfileRepository.saveFromFirebaseUser(this@LoginActivity, user)
                            openMain()
                        } else {
                            showError(task.exception?.localizedMessage ?: getString(R.string.google_sign_in_failed))
                        }
                    }
            } catch (exception: GetCredentialException) {
                showError(exception.localizedMessage ?: getString(R.string.google_sign_in_failed))
            } catch (exception: Exception) {
                showError(exception.localizedMessage ?: getString(R.string.google_sign_in_failed))
            }
        }
    }

    private fun setLoading(loading: Boolean) {
        binding.btnContinueGoogle.isEnabled = !loading
        binding.progressLogin.visibility = if (loading) View.VISIBLE else View.GONE
        binding.tvLoginError.visibility = View.GONE
    }

    private fun showError(message: String) {
        setLoading(false)
        binding.tvLoginError.text = message
        binding.tvLoginError.visibility = View.VISIBLE
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        })
        finish()
    }
}