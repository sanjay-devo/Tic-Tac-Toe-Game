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
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.tictactoe.icc.databinding.ActivityLoginBinding
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

class LoginActivity : AppCompatActivity() {

    companion object {
        private const val TAG = "LoginActivity"
        private const val SIGN_IN_TIMEOUT_MS = 45_000L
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
        // Button-triggered flow: GetSignInWithGoogleOption always shows the Google account
        // picker (and lets the user add an account), unlike GetGoogleIdOption which throws
        // NoCredentialException on devices where no account has been used with the app yet.
        val signInOption = GetSignInWithGoogleOption.Builder(webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        lifecycleScope.launch {
            try {
                // No timeout here: the user may take as long as needed to pick an account.
                val result = credentialManager.getCredential(this@LoginActivity, request)
                val credential = result.credential
                if (credential !is CustomCredential ||
                    credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    Log.e(TAG, "Credential Manager returned an unsupported credential: ${credential::class.java.name}")
                    showError(getString(R.string.google_sign_in_failed))
                    return@launch
                }

                val googleCredential = try {
                    GoogleIdTokenCredential.createFrom(credential.data)
                } catch (exception: GoogleIdTokenParsingException) {
                    Log.e(TAG, "Invalid Google ID token response", exception)
                    showError(getString(R.string.google_sign_in_failed))
                    return@launch
                }
                val firebaseCredential = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
                signInWithFirebase(firebaseCredential)
            } catch (exception: GetCredentialCancellationException) {
                Log.i(TAG, "User cancelled Google sign-in")
                setLoading(false)
            } catch (exception: NoCredentialException) {
                Log.w(TAG, "No Google credentials are available", exception)
                showError(getString(R.string.google_sign_in_no_credentials))
            } catch (exception: GetCredentialException) {
                Log.e(TAG, "Credential Manager sign-in failed (${exception.type})", exception)
                showError(getString(R.string.google_sign_in_failed_with_reason, exception.errorMessage ?: exception.type))
            } catch (exception: CancellationException) {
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