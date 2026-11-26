package com.oas.ghio.di

import com.oas.ghio.constant.AppPaths
import com.oas.ghio.log.AzurPilotLogSource
import com.oas.ghio.log.AppLogWriter
import com.oas.ghio.log.LogCleaner
import com.oas.ghio.log.LogExportService
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * 日志链路绑定：app 侧写入器、AzurPilot 日志源、冷启动清理与导出服务
 *
 * Log pipeline bindings: the app-side writer, the AzurPilot log source,
 * cold-start cleanup, and the export service.
 */
val logModule = module {
    single { AppLogWriter() }
    single { AzurPilotLogSource(androidContext()) }
    single { LogCleaner(get()) }
    single {
        LogExportService(
            context = androidContext(),
            baseDir = { AppPaths.ROOT },
            launcherRoots = { listOf(AppPaths.LOG_DIR, AppPaths.DEBUG_DIR) },
            logDir = { get<AzurPilotLogSource>().logDir() },
        )
    }
}
