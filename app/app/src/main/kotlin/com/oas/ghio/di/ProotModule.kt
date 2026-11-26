package com.oas.ghio.di

import com.oas.ghio.oas.OasApiClient
import com.oas.ghio.oas.OasConsoleRepository
import com.oas.ghio.oas.WebConsoleUpdater
import com.oas.ghio.proot.AndroidControlAuth
import com.oas.ghio.proot.AzurPilotGateway
import com.oas.ghio.proot.AzurPilotPreferenceStore
import com.oas.ghio.proot.AzurPilotPreferences
import com.oas.ghio.proot.AzurPilotRepository
import com.oas.ghio.proot.AzurPilotRunController
import com.oas.ghio.proot.ProotHost
import com.oas.ghio.ocr.OcrServer
import org.koin.android.ext.koin.androidApplication
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.module

/**
 * PRoot 运行时绑定：会话宿主、运行控制器、WebSocket 网关、偏好存储与仓库
 *
 * PRoot runtime bindings: the session host, run controller, WebSocket
 * gateway, preference store, and repository.
 */
val prootModule = module {
    single { OcrServer(androidContext(), get()) }
    single { ProotHost(androidApplication(), get(named<AppCoroutineScope>()), get(), get(), get()) }
    single {
        val autoUpdater = get<com.oas.ghio.provision.RuntimeAutoUpdater>()
        AzurPilotRunController(
            androidApplication(),
            get(named<AppCoroutineScope>()),
            get(),
            get(),
            autoUpdateBusy = autoUpdater.busy,
            tryBeginHotUpdate = autoUpdater::tryBeginHotUpdate,
            endHotUpdate = autoUpdater::endHotUpdate,
            onHotUpdateSettled = get<com.oas.ghio.provision.RootfsProvisioner>()::refreshSourceUpdateCheck,
        )
    }
    // /api/v1/ws 富接口：原生界面（总览 / 配置 / 统计 / 设置）的全部数据来源
    // 订阅只有 repository 一处发出——events.subscribe 是整体替换语义，两处各订一次会互相顶掉
    single { com.oas.ghio.remoteaccess.RemotePairings(androidContext()) }
    single { AzurPilotGateway(get(named<AppCoroutineScope>()), get()) }
    single<AzurPilotPreferenceStore> { AzurPilotPreferences(androidContext()) }
    single { AzurPilotRepository(get(named<AppCoroutineScope>()), get(), get(), get(), androidContext(), get()) }
    single { OasApiClient { AndroidControlAuth.get(androidContext()) } }
    single { OasConsoleRepository(get(named<AppCoroutineScope>()), get(), get()) }
    single { WebConsoleUpdater(androidApplication(), get()) }
}
