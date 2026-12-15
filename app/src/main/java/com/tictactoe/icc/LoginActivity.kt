package com.tictactoe.icc

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.tictactoe.icc.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicBoolean

class LoginActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "LoginActivity"
        private const val SIGN_IN_TIMEOUT_MS = 30_000L
    }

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
                val result = withTimeout(SIGN_IN_TIMEOUT_MS) {
                    credentialManager.getCredential(this@LoginActivity, request)
                }
                val credential = result.credential
                if (credential !is CustomCredential ||
                    credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    Log.e(TAG, "Credential Manager returned an unsupported credential: ${credential::class.java.name}")
                    showError(getString(R.string.google_sign_in_failed))
                    return@launch
                }

                val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
                signInWithFirebase(firebaseCredential)
            } catch (exception: TimeoutCancellationException) {
                Log.e(TAG, "Credential Manager request timed out after ${SIGN_IN_TIMEOUT_MS}ms", exception)
                showError(getString(R.string.google_sign_in_timed_out))
            } catch (exception: NoCredentialException) {
                Log.w(TAG, "No Google credentials are available", exception)
                showError(getString(R.string.google_sign_in_no_credentials))
            } catch (exception: GetCredentialException) {
                Log.e(TAG, "Credential Manager sign-in failed (${exception.type})", exception)
                showError(exception.localizedMessage ?: getString(R.string.google_sign_in_failed))
            } catch (exception: CancellationException) {
                Log.w(TAG, "Google sign-in coroutine was cancelled", exception)
                setLoading(false)
                throw exception
            } catch (exception: Exception) {
                Log.e(TAG, "Unexpected error during Google sign-in", exception)
                showError(exception.localizedMessage ?: getString(R.string.google_sign_in_failed))
            }
        }
    }

    private fun signInWithFirebase(firebaseCredential: AuthCredential) {
        val completed = AtomicBoolean(false)
        val handler = Handler(Looper.getMainLooper())
        val timeout = Runnable {
            if (completed.compareAndSet(false, true)) {
                Log.e(TAG, "Firebase sign-in timed out after ${SIGN_IN_TIMEOUT_MS}ms")
                showError(getString(R.string.google_sign_in_timed_out))
            }
        }
        handler.postDelayed(timeout, SIGN_IN_TIMEOUT_MS)

        val signInTask = try {
            auth.signInWithCredential(firebaseCredential)
        } catch (exception: Exception) {
            if (completed.compareAndSet(false, true)) {
                handler.removeCallbacks(timeout)
                Log.e(TAG, "Unable to start Firebase sign-in", exception)
                showError(exception.localizedMessage ?: getString(R.string.google_sign_in_failed))
            }
            return
        }

        signInTask
            .addOnCompleteListener(this) { task ->
                if (!completed.compareAndSet(false, true)) return@addOnCompleteListener
                handler.removeCallbacks(timeout)

                val user = if (task.isSuccessful) task.result?.user else null
                if (task.isSuccessful && user != null) {
                    Log.i(TAG, "Firebase sign-in succeeded for uid=${user.uid}")
                    setLoading(false)
                    try {
                        UserProfileRepository.saveFromFirebaseUser(this, user)
                    } catch (exception: Exception) {
                        Log.e(TAG, "Failed to save signed-in user profile", exception)
                    }
                    openMain()
                } else {
                    Log.e(TAG, "Firebase sign-in failed", task.exception)
                    showError(task.exception?.localizedMessage ?: getString(R.string.google_sign_in_failed))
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