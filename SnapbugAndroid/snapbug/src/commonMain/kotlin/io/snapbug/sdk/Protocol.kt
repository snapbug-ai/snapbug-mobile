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
                // Кусок APK фикса (режим установки без adb): `{runId, offset, length ≤ 512 КБ}`.
                const val FixApkRead = "fixApkRead"
                const val RequestPolicy = "requestPolicy"
                // Передача пакета `.snapbug` одним файлом (тело — JSON, чанки — бинарные кадры SBP1).
                const val PackageOffer = "packageOffer"
                const val PackageEnd = "packageEnd"
                // Чат и прогоны Flow с телефона (демон проксирует в движок, см. FlowMobileHandler).
                const val ChatList = "chatList"
                const val ChatOpen = "chatOpen"
                const val ChatSend = "chatSend"
                const val ChatStop = "chatStop"
                const val RunOpen = "runOpen"
                const val RunAnswer = "runAnswer"
                const val RunGate = "runGate"
                const val ManagerSend = "managerSend"
                const val ManagerResolve = "managerResolve"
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
                // Result of an on-inspector voice-note transcription (Whisper on the daemon).
                // Correlated to the pending request via requestId; recognition never runs on-device.
                const val TranscribeResult = "transcribeResult"
                const val BuildsResponse = "buildsResponse"
                const val BuildDetailResponse = "buildDetailResponse"
                const val TaskStatusUpdate = "taskStatusUpdate"
                const val TaskList = "taskList"
                const val TaskDetailResponse = "taskDetailResponse"
                const val TaskImageResponse = "taskImageResponse"
                const val InstallProgress = "installProgress"
                // Ответ на `fixApkRead`: `{runId, offset, data: base64, error?}`.
                const val FixApkData = "fixApkData"
                const val Policy = "policy"
                // Ответы десктопа на передачу пакета `.snapbug`.
                const val PackageAccept = "packageAccept"
                const val PackageAck = "packageAck"
                const val PackageReject = "packageReject"
                // Чат и прогоны Flow на телефоне: ответы на запросы и пуш событий движка.
                const val FlowResult = "flowResult"
                const val ChatListResponse = "chatListResponse"
                const val ChatSnapshot = "chatSnapshot"
                const val ChatMessage = "chatMessage"
                const val RunSnapshot = "runSnapshot"
                const val RunUpdate = "runUpdate"
                const val ManagerUpdate = "managerUpdate"
            }
        }
    }
}
