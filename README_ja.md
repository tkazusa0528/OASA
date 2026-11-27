# OAS Android

Android 端末とエミュレーターで OnmyojiAutoScript を実行するネイティブホストです。タスク設定、スケジューラー、ログ、統計、仮想画面プレビューを提供し、Python タスクは端末内の Ubuntu/proot 環境で動作します。

[简体中文](README.md) · [English](README_en.md) · [繁體中文](README_zh-TW.md)

## 案内

- [プロジェクトの契約](doc/project-contract.md)：責務、事実の確認元、検証範囲。
- [アーキテクチャとインストール](doc/multi-arch.md)：共通更新 APK と整合する実行環境。
- [ビルドと公開](doc/release-channel.md)：コマンド、署名、マニフェスト、復旧記録。
- [技術文書](doc/README.md) · [現在の引き継ぎ](handoff/latest.md)。

## インストールと更新

配布先は [このリポジトリの Releases](https://github.com/tkazusa0528/OASA/releases/tag/oas-android-latest) です。利用可能な版は実際の公開添付ファイルで確認してください。ローカルビルドやテストは公開済みの証明ではありません。

- ARM64 端末の初回導入には同じアーキテクチャの完全版 APK を使用します。
- 既存環境では共通軽量更新 APK を使用し、設定とコンテナを保持します。
- MuMu は ARM 変換を優先する場合があります。バックアップと署名確認後、手順に従いネイティブ ABI を明示します。アンインストールでデータを消去しません。
- ローカルテスト署名と正式 CI 署名は異なる場合があります。未確認で上書きしないでください。

## ローカル開発

```powershell
.\build-local.ps1 -CheckOnly
.\build-local.ps1 -Mode Slim -Abi universal -Variant release -Signing Debug
```

既定ではビルドのみを行い、インストール、再起動、公開は行いません。依存関係と引数は `Get-Help .\build-local.ps1 -Detailed` で確認できます。Python タスクは独立した `OnmyojiAutoScript` リポジトリ（`self` ブランチ）で管理します。

[1.3.294 のローカル検証記録](doc/native-runtime-validation-20261127.md) は記載された MuMu の動作だけを対象とします。実機、CI、他のタスクは個別の検証が必要です。

## 出典とライセンス

AzurPilot for Android の基盤を継承し、OnmyojiAutoScript を実行します。上流の帰属、互換識別子、ライセンスを保持します：[LICENSE](LICENSE)、[AzurPilot](LICENSE-AzurPilot)、[ALAS/AOS](LICENSE-ALAS-AOS)、[MaaFwApp](LICENSE-MaaFwApp)。[履歴資料](doc/history/README.md)も参照してください。
