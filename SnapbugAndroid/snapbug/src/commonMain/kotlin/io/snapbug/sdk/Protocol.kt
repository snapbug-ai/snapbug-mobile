package io.snapbug.sdk

object Protocol {
    object FromDevice {

        object Analytics {
            const val Plugin = "Analytics"

            object Method {
                const val AddItems = "AddItems"
            }
        }

        object Dashboard {
            const val Plugin = "Dashboard"

            object Method {
                const val Update = "update"
            }
        }

        object Device {
            const val Plugin = "device"

            object Method {
                const val RegisterDevice = "registerDevice"
                const val AppIcon = "appIcon"
            }
        }

        object Database {
            const val Plugin = "database"

            object Method {
                const val Query = "query"
                const val GetDatabases = "getDatabases"
                const val LogQuery = "logQuery"
            }
        }

        object Deeplink {
            const val Plugin = "Deeplink"

            object Method {
                const val GetDeeplinks = "GetDeeplinks"
            }
        }

        object Files {
            const val Plugin = "files"

            object Method {
                const val ListFiles = "listFiles"
            }
        }

        object Images {
            const val Plugin = "images"

            object Method {
                const val LogNetworkImage = "logNetworkCall"
            }
        }

        object Network {
            const val Plugin = "network"

            object Method {
                const val LogNetworkCallRequest = "logNetworkCallRequest"
                const val LogNetworkCallResponse = "logNetworkCallResponse"
                const val LogWebSocketEvent = "logWebSocketEvent"
                const val RegisterWebSocketIds = "registerWebSocketIds"
            }
        }

        object SharedPreferences {
            const val Plugin = "sharedPreferences"

            object Method {
                const val GetSharedPreferences = "getSharedPreferences"
                const val GetSharedPreferenceValue = "getSharedPreferenceValue"
            }
        }

        object Table {
            const val Plugin = "Table"

            object Method {
                const val AddItems = "AddItems"
            }
        }

        object CrashReporter {
            const val Plugin = "CrashReporter"

            object Method {
                const val ReportCrash = "reportCrash"
            }
        }

        object DebugFeedback {
            const val Plugin = "debugFeedback"

            object Method {
                const val RequestBuilds = "requestBuilds"
                const val RequestBuildDetail = "requestBuildDetail"
                const val RequestBuildApk = "requestBuildApk"
                const val ListTasks = "listTasks"
                const val RequestTaskDetail = "requestTaskDetail"
                const val RequestTaskImage = "requestTaskImage"
                const val InstallTask = "installTask"
                // Fix APK chunk (install without adb): `{runId, offset, length ≤ 512 KB}`.
                const val FixApkRead = "fixApkRead"
                const val RequestPolicy = "requestPolicy"
                // Live dictation: 16 kHz mono PCM16 LE streamed while the user speaks, recognized on
                // the daemon. Bodies: `dictationStart{sessionId, lang?}`, `dictationAudio{sessionId,
                // seq, pcm: base64}` (seq from 0, ~250 ms per message), `dictationStop{sessionId}`.
                const val DictationStart = "dictationStart"
                const val DictationAudio = "dictationAudio"
                const val DictationStop = "dictationStop"
                // Transfers a `.snapbug` package as one file (body is JSON, chunks are SBP1 binary frames).
                const val PackageOffer = "packageOffer"
                const val PackageEnd = "packageEnd"
                // Chat and fix runs from the phone, proxied by the desktop.
                const val ChatList = "chatList"
                const val ChatOpen = "chatOpen"
                const val ChatSend = "chatSend"
                const val ChatStop = "chatStop"
                const val RunOpen = "runOpen"
                const val RunAnswer = "runAnswer"
                const val RunGate = "runGate"
                // Start a fix run for a report from the phone: `{taskId, autopilot}`; dismiss: `{taskId}`.
                const val RunStart = "runStart"
                const val RunDismiss = "runDismiss"
                const val ManagerSend = "managerSend"
                const val ManagerResolve = "managerResolve"
                // Project picker on the phone: list `{requestId}` -> `projectListResponse`;
                // move an issue `{requestId, taskId, projectId}` -> `flowResult`.
                const val ProjectList = "projectList"
                const val IssueSetProject = "issueSetProject"
                // Can this report be verified on a device? `{requestId, appId, platform}`
                // -> `verifyAvailabilityResponse`. Read-only.
                const val VerifyAvailability = "verifyAvailability"
            }
        }

        object Logs {
            const val Plugin = "logs"

            object Method {
                const val LogEntry = "logEntry"
            }
        }

        object Performance {
            const val Plugin = "performance"

            object Method {
                const val Metrics = "metrics"
            }
        }

    }

    object ToDevice {

        object Analytics {
            const val Plugin = "Analytics"

            object Method {
            }
        }

        object Dashboard {
            const val Plugin = "Dashboard"

            object Method {
                const val OnClick = "onClick"
                const val OnFormSubmitted = "onFormSubmitted"
                const val OnTextFieldSubmitted = "onTextFieldSubmitted"
                const val OnCheckBoxValueChanged = "onCheckBoxValueChanged"
            }
        }

        object Database {
            const val Plugin = "database"

            object Method {
                const val Query = "query"
                const val GetDatabases = "getDatabases"
            }
        }

        object Device {
            const val Plugin = "device"

            object Method {
                const val GetAppIcon = "getAppIcon"
                const val RestartApp = "restartApp"
            }
        }

        object Files {
            const val Plugin = "files"

            object Method {
                const val ListFiles = "listFiles"
                const val DeleteFile = "deleteFile"
                const val DeleteFiles = "deleteFiles"
                const val DeleteFolderContent = "deleteFolderContent"
                const val GetFile = "getFile"
            }
        }

        object Network {
            const val Plugin = "network"

            object Method {
                const val SetupMocks = "setupMocks"
                const val SetupBadNetworkConfig = "setupBadNetworkConfig"
                const val WebsocketMockMessage = "websocketMockMessage"
            }
        }

        object SharedPreferences {
            const val Plugin = "sharedPreferences"

            object Method {
                const val GetSharedPreferences = "getSharedPreferences"
                const val GetSharedPreferenceValue = "getSharedPreferenceValue"
                const val SetSharedPreferenceValue = "setSharedPreferenceValue"
            }
        }

        object Table {
            const val Plugin = "Table"

            object Method {
                const val AddItems = "AddItems"
            }
        }

        object DebugFeedback {
            const val Plugin = "debugFeedback"

            object Method {
                // Voice-note transcription result from the desktop (never runs on-device),
                // matched to the pending request by requestId.
                const val TranscribeResult = "transcribeResult"
                // Live dictation text, only to the device that started the session:
                // `{sessionId, committed, partial, final, error?, unavailable?, percent?}`.
                const val DictationText = "dictationText"
                const val BuildsResponse = "buildsResponse"
                const val BuildDetailResponse = "buildDetailResponse"
                const val TaskStatusUpdate = "taskStatusUpdate"
                const val TaskList = "taskList"
                const val TaskDetailResponse = "taskDetailResponse"
                const val TaskImageResponse = "taskImageResponse"
                const val InstallProgress = "installProgress"
                // Reply to `fixApkRead`: `{runId, offset, data: base64, error?}`.
                const val FixApkData = "fixApkData"
                const val Policy = "policy"
                // Desktop replies to a `.snapbug` package transfer.
                const val PackageAccept = "packageAccept"
                const val PackageAck = "packageAck"
                const val PackageReject = "packageReject"
                // Replies to chat/run requests and pushed run events.
                const val FlowResult = "flowResult"
                const val ChatListResponse = "chatListResponse"
                const val ChatSnapshot = "chatSnapshot"
                const val ChatMessage = "chatMessage"
                const val RunSnapshot = "runSnapshot"
                const val RunUpdate = "runUpdate"
                const val ManagerUpdate = "managerUpdate"
                // Reply to `projectList`: `{requestId, projects:[{id, name}]}` (never repository paths).
                const val ProjectListResponse = "projectListResponse"
                // Reply to `verifyAvailability`: `{requestId, available, reason?}`; reason is a code, the SDK localizes it.
                const val VerifyAvailabilityResponse = "verifyAvailabilityResponse"
            }
        }
    }
}
