// Android 16+ AppFunctionService exposing Smart Dialer voicemails, call recordings, summaries,
// to-dos, and triage labels to system AI assistants (Muse, ChatGPT, Gemini, etc.) — 100% offline.

package dev.smartdialer.assistant

import android.app.appfunctions.AppFunctionException
import android.app.appfunctions.AppFunctionService
import android.app.appfunctions.ExecuteAppFunctionRequest
import android.app.appfunctions.ExecuteAppFunctionResponse
import android.app.appsearch.GenericDocument
import android.content.Intent
import android.content.pm.SigningInfo
import android.os.Build
import android.os.CancellationSignal
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import dev.smartdialer.MainActivity
import dev.smartdialer.aftercall.ACTION_OPEN_NOTES
import dev.smartdialer.aftercall.EXTRA_NOTES_CALL
import dev.smartdialer.appGraph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@RequiresApi(Build.VERSION_CODES.BAKLAVA)
class SmartDialerAppFunctionService : AppFunctionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onExecuteFunction(
        request: ExecuteAppFunctionRequest,
        callingPackage: String,
        callingPackageSigningInfo: SigningInfo,
        cancellationSignal: CancellationSignal,
        callback: OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>,
    ) {
        val job = serviceScope.launch {
            try {
                val graph = applicationContext.appGraph
                val repos = graph.realData.repositories
                val bridge = SmartDialerAssistantBridge(
                    messages = repos.messages,
                    notes = repos.notes,
                    transcripts = repos.transcripts,
                    voicemailSummaries = graph.recording.voicemailSummariesState,
                    labels = graph.recording.summaryLabels,
                    openTarget = ::launchTarget,
                )
                val params = request.parameters
                val resultJson = when (request.functionIdentifier) {
                    FN_GET_REMINDERS -> bridge.getActionableReminders(
                        limit = params.optionalInt("limit"),
                    )

                    FN_LIST_VOICEMAILS -> bridge.listVoicemails(
                        limit = params.optionalInt("limit"),
                        label = params.optionalString("label"),
                        unreadOnly = params.optionalBoolean("unreadOnly"),
                    )

                    FN_GET_VOICEMAIL -> {
                        val id = params.optionalString("messageId")
                            ?: throw AppFunctionException(
                                AppFunctionException.ERROR_INVALID_ARGUMENT,
                                "Missing required parameter: messageId",
                            )
                        bridge.getVoicemail(id)
                    }

                    FN_LIST_RECORDINGS -> bridge.listRecordings(
                        limit = params.optionalInt("limit"),
                        query = params.optionalString("query"),
                        label = params.optionalString("label"),
                    )

                    FN_GET_CALL_NOTES -> {
                        val id = params.optionalString("callId")
                            ?: throw AppFunctionException(
                                AppFunctionException.ERROR_INVALID_ARGUMENT,
                                "Missing required parameter: callId",
                            )
                        bridge.getCallNotes(id)
                    }

                    FN_OPEN_ITEM -> {
                        val kind = params.optionalString("kind")
                            ?: throw AppFunctionException(
                                AppFunctionException.ERROR_INVALID_ARGUMENT,
                                "Missing required parameter: kind",
                            )
                        bridge.openItem(kind, params.optionalString("id"))
                    }

                    else -> throw AppFunctionException(
                        AppFunctionException.ERROR_FUNCTION_NOT_FOUND,
                        "Unknown function: ${request.functionIdentifier}",
                    )
                }

                val doc = GenericDocument.Builder<GenericDocument.Builder<*>>("", "", "")
                    .setPropertyString(ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE, resultJson)
                    .build()
                callback.onResult(ExecuteAppFunctionResponse(doc))
            } catch (cancelled: CancellationException) {
                callback.onError(
                    AppFunctionException(AppFunctionException.ERROR_CANCELLED, "Cancelled"),
                )
            } catch (failed: AppFunctionException) {
                callback.onError(failed)
            } catch (failed: Exception) {
                callback.onError(
                    AppFunctionException(
                        AppFunctionException.ERROR_APP_UNKNOWN_ERROR,
                        failed.message ?: "AppFunction execution failed",
                    ),
                )
            }
        }
        cancellationSignal.setOnCancelListener { job.cancel() }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun launchTarget(kind: String, id: String?): Boolean {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        when (kind) {
            "voicemail", "message" -> {
                if (id.isNullOrBlank()) return false
                intent.setAction(ACTION_OPEN_MESSAGE).putExtra(EXTRA_MESSAGE, id)
            }

            "call", "recording", "notes" -> {
                if (id.isNullOrBlank()) return false
                intent.setAction(ACTION_OPEN_NOTES).putExtra(EXTRA_NOTES_CALL, id)
            }

            "messages", "recordings" -> {
                // Opens the main activity cleanly.
            }

            else -> return false
        }
        startActivity(intent)
        return true
    }

    private fun GenericDocument.optionalString(name: String): String? =
        if (name in propertyNames) getPropertyString(name) else null

    private fun GenericDocument.optionalInt(name: String): Int? =
        if (name in propertyNames) getPropertyLong(name).toInt() else null

    private fun GenericDocument.optionalBoolean(name: String): Boolean? =
        if (name in propertyNames) getPropertyBoolean(name) else null
}
