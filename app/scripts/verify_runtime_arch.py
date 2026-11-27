"""在独立 JVM 中验证真实 RuntimeArch 的架构防护，不运行仓库孤立单测。

Verifies the real RuntimeArch guard on a standalone JVM without the orphaned test suite.
"""
import pathlib,subprocess,json,os
import tempfile
base=pathlib.Path(tempfile.mkdtemp(prefix='oas-compat-jvm-'))
files={
'Build.kt':'''package android.os
object Build { @JvmField var SUPPORTED_ABIS = arrayOf("x86_64") }
''',
'Context.kt':'''package android.content
class Info(var nativeLibraryDir:String)
open class Context(val applicationInfo:Info) { fun getString(id:Int,vararg args:Any):String = args.joinToString("/") }
''',
'R.kt':'''package com.oas.ghio
object R { object string { const val runtime_arch_mismatch=1 } }
''',
'Check.kt':'''import com.oas.ghio.provision.RuntimeArch
import android.content.Context
import android.content.Info
import android.os.Build
import java.io.File
fun main(args:Array<String>) {
 val dir=File(args[0]); val root=File(dir,"root");val native=File(dir,"native");native.mkdirs()
 fun elf(file:File,machine:Int) { file.parentFile.mkdirs();val h=ByteArray(20);byteArrayOf(127,69,76,70,2,1).copyInto(h);h[18]=machine.toByte();h[19]=(machine shr 8).toByte();file.writeBytes(h) }
 fun setup(machine:Int,abi:String) { elf(File(native,"libproot.so"),machine);elf(File(native,"libproot-loader.so"),machine);elf(File(root,"opt/oas/.venv/bin/python"),machine);File(root,"opt/oas/BUILD_MANIFEST").writeText("{\\\"rootfs_arch\\\":\\\"$abi\\\"}") }
 val ctx=Context(Info(native.path));setup(62,"x86_64");check(RuntimeArch.incompatibility(ctx,root)==null);println("PASS native x86_64")
 elf(File(native,"libproot.so"),183);check(RuntimeArch.incompatibility(ctx,root)!=null);println("PASS mixed host blocked")
 setup(62,"arm64-v8a");check(RuntimeArch.incompatibility(ctx,root)!=null);println("PASS wrong manifest blocked")
 setup(62,"x86_64");File(native,"libproot-loader.so").writeText("broken");check(RuntimeArch.incompatibility(ctx,root)!=null);println("PASS corrupt loader blocked")
 Build.SUPPORTED_ABIS=arrayOf("arm64-v8a");setup(183,"arm64-v8a");check(RuntimeArch.incompatibility(ctx,root)==null);println("PASS native ARM64")
 File(root,"opt/oas/.venv/bin/python").delete();check(RuntimeArch.incompatibility(ctx,root)!=null);println("PASS missing Python blocked")
}
'''}
repo = pathlib.Path(__file__).resolve().parents[2]
update_source = (repo/'app/app/src/main/kotlin/com/oas/ghio/update/AppUpdateManager.kt').read_text(encoding='utf-8')
selection = update_source[update_source.index('data class AppUpdateInfo('):update_source.index('/**\n * 更新流程')]
files['Update.kt'] = 'package com.oas.ghio.update\nimport org.json.JSONObject\nimport com.oas.ghio.provision.RuntimeArch\n' + selection
files['ReleaseUrls.kt'] = 'package com.oas.ghio.update\nobject ReleaseUrls { fun isReleaseUrl(url:String) = url.startsWith("https://") }'
files['Json.kt'] = """package org.json
import kotlinx.serialization.json.*
class JSONObject(val value:JsonObject) {
 constructor(text:String):this(Json.parseToJsonElement(text).jsonObject)
 fun optJSONObject(key:String)=(value[key] as? JsonObject)?.let(::JSONObject)
 fun optJSONArray(key:String)=(value[key] as? JsonArray)?.let(::JSONArray)
 fun getString(key:String)=value.getValue(key).jsonPrimitive.content
 fun getInt(key:String)=getString(key).toInt()
 fun getLong(key:String)=getString(key).toLong()
}
class JSONArray(val value:JsonArray) {
 fun length()=value.size
 fun optString(index:Int)=value[index].jsonPrimitive.content
}
"""
artifact={'url':'https://example.com/universal.apk','sha256':'0'*64,'size':100,'supportedAbis':['arm64-v8a','x86_64']}
manifest={'versionCode':2,'versionName':'test','updateApks':{a:artifact for a in ['arm64-v8a','x86_64']}}
wrong={'versionCode':2,'versionName':'test','updateApks':{'x86_64':dict(artifact,supportedAbis=['arm64-v8a'])}}
legacy={'versionCode':2,'versionName':'test','apkUrl':artifact['url'],'apkSha256':'0'*64,'apkSize':100}
checks='package com.oas.ghio.update\nimport org.json.JSONObject\nfun verifyUpdates() {\n'
for data,abi,accept in [(manifest,'x86_64',True),(manifest,'arm64-v8a',True),(wrong,'x86_64',False),(legacy,'x86_64',False),({'versionCode':2,'versionName':'test','updateApks':{'arm64-v8a':artifact}},'x86_64',False)]:
 checks+=' check((parseAppUpdateInfo(JSONObject("""'+json.dumps(data)+'"""),"'+abi+'") != null) == '+str(accept).lower()+')\n'
checks+=' println("PASS update selection: both native ABIs, missing ABI, conflicting declaration, legacy ambiguity")\n}'
files['UpdateChecks.kt']=checks
files['Check.kt']=files['Check.kt'].replace('val dir=File(args[0]);','com.oas.ghio.update.verifyUpdates(); val dir=File(args[0]);')

for name,text in files.items():(base/name).write_text(text,encoding='utf-8')
gradle=next((pathlib.Path(os.environ.get('GRADLE_USER_HOME', str(pathlib.Path.home()/'.gradle')))/'wrapper/dists/gradle-9.4.1-bin').glob('*/gradle-9.4.1/lib'));cp=os.pathsep.join(str(p) for p in gradle.glob('*.jar') if p.name.startswith(('kotlin-stdlib-', 'kotlin-reflect-', 'kotlin-compiler-embeddable-', 'kotlinx-serialization-', 'kotlinx-coroutines-', 'annotations-', 'trove4j-')))
runtime=pathlib.Path(__file__).resolve().parents[1]/'app/src/main/kotlin/com/oas/ghio/provision/RuntimeArch.kt'
subprocess.run(['java','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-classpath',cp,'-d',str(base/'checks.jar'),str(runtime)]+[str(base/f) for f in files],check=True)
subprocess.run(['java','-cp',str(base/'checks.jar')+os.pathsep+cp,'CheckKt',str(base/'fixtures')],check=True)
