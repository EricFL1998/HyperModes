package com.banana.hypermodes.thirdparty

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Process
import io.github.ericfl1998.hypermodes.sdk.ActionCatalog
import io.github.ericfl1998.hypermodes.sdk.ActionCatalogParser
import io.github.ericfl1998.hypermodes.sdk.ActionContext
import io.github.ericfl1998.hypermodes.sdk.ActionProtocol
import io.github.ericfl1998.hypermodes.sdk.AndroidResourceResolver
import io.github.ericfl1998.hypermodes.sdk.CatalogIssue
import io.github.ericfl1998.hypermodes.sdk.CatalogLoadResult
import io.github.ericfl1998.hypermodes.sdk.CatalogLoadStatus
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class DiscoveredProvider(
    val packageName: String,
    val appLabel: String,
    val description: String?,
    val userId: Int,
    val versionCode: Long,
    val signerDigest: String,
    val signerHistory: Set<String>,
    val services: List<ComponentName>,
    val conflict: Boolean,
    val catalogResult: CatalogLoadResult?,
    val issues: List<CatalogIssue>
) {
    val catalog: ActionCatalog? get() = catalogResult?.catalog
    val actions get() = if (conflict) emptyList() else catalog?.actions.orEmpty()
    val serviceComponent: ComponentName? get() = services.singleOrNull()
    val hasCatalog: Boolean get() = catalogResult != null

    fun signerShort(): String = signerDigest.take(16)
}

data class DiscoverySnapshot(
    val providers: List<DiscoveredProvider>,
    val issues: List<CatalogIssue> = emptyList()
) {
    fun provider(packageName: String): DiscoveredProvider? = providers.firstOrNull { it.packageName == packageName }
}

/**
 * Queries Android for third-party SDK provider services, reads each provider's APK
 * catalog and resolves localized strings from the third-party app's resources.
 */
object ThirdPartyDiscovery {

    private const val TAG = "ThirdPartyDiscovery"

    // Keyed by user / package / version / lastUpdateTime / language: APK updates and
    // locale changes produce a new key, while repeated picker opens reuse parsed XML.
    private val catalogCache = ConcurrentHashMap<String, CatalogLoadResult>()

    fun discover(context: Context): DiscoverySnapshot {
        val pm = context.packageManager
        val intent = Intent(ActionProtocol.ACTION_PROVIDER)
        val flags = PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        val resolved = try {
            pm.queryIntentServices(intent, flags)
        } catch (e: Exception) {
            return DiscoverySnapshot(
                emptyList(),
                listOf(
                    CatalogIssue(
                        CatalogIssue.Severity.ERROR,
                        CatalogIssue.Code.INVALID_FIELD,
                        "无法查询第三方接入服务：${e.message}"
                    )
                )
            )
        }
        val byPackage = resolved.groupBy { it.serviceInfo?.packageName ?: return@groupBy "" }
            .filterKeys { it.isNotEmpty() }
        val providers = byPackage.keys.sorted().mapNotNull { packageName ->
            discoverPackageInternal(context, packageName, byPackage[packageName].orEmpty())
        }
        return DiscoverySnapshot(providers)
    }

    fun discoverPackage(context: Context, packageName: String): DiscoveredProvider? {
        val pm = context.packageManager
        val packageInfo = try {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(
                    (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA).toLong()
                )
            )
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val intent = Intent(ActionProtocol.ACTION_PROVIDER).setPackage(packageName)
        val flags = PackageManager.ResolveInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        val resolved = try {
            pm.queryIntentServices(intent, flags)
        } catch (_: Exception) {
            emptyList()
        }
        return discoverPackageInternal(context, packageName, resolved, packageInfo)
    }

    private fun discoverPackageInternal(
        context: Context,
        packageName: String,
        resolved: List<android.content.pm.ResolveInfo>,
        preloaded: android.content.pm.PackageInfo? = null
    ): DiscoveredProvider? {
        val pm = context.packageManager
        val packageInfo = preloaded ?: try {
            pm.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(
                    (PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA).toLong()
                )
            )
        } catch (_: PackageManager.NameNotFoundException) {
            return null
        }
        val appInfo = packageInfo.applicationInfo ?: return null
        val issues = mutableListOf<CatalogIssue>()

        val serviceInfos: List<ServiceInfo> = resolved
            .mapNotNull { it.serviceInfo }
            .filter { it.packageName == packageName }
            .distinctBy { ComponentName(it.packageName, it.name) }

        val components = serviceInfos.map { ComponentName(it.packageName, it.name) }
        val conflict = components.size > 1
        if (conflict) {
            issues += CatalogIssue(
                CatalogIssue.Severity.ERROR,
                CatalogIssue.Code.INVALID_FIELD,
                "接入声明冲突：该应用声明了 ${components.size} 个接入服务"
            )
        } else if (components.isEmpty()) {
            issues += CatalogIssue(
                CatalogIssue.Severity.ERROR,
                CatalogIssue.Code.MISSING_CATALOG,
                "未找到 SDK 执行服务（${ActionProtocol.ACTION_PROVIDER}）"
            )
        }

        val signing = extractSigning(packageInfo)
        val versionCode = packageInfo.longVersionCode
        val user = Process.myUid() / 100000
        val locale = Locale.getDefault().toLanguageTag()
        val cacheKey = "$user|$packageName|$versionCode|${packageInfo.lastUpdateTime}|$locale"

        var catalogResult: CatalogLoadResult? = null
        if (!conflict && serviceInfos.isNotEmpty()) {
            val cached = catalogCache[cacheKey]
            if (cached != null) {
                catalogResult = cached
            } else {
                val serviceInfo = serviceInfos.single()
                val metadata = serviceInfo.metaData?.getInt(ActionProtocol.ACTION_CATALOG) ?: 0
                if (metadata == 0) {
                    val result = CatalogLoadResult(
                        CatalogLoadStatus.CORRUPT,
                        null,
                        listOf(
                            CatalogIssue(
                                CatalogIssue.Severity.ERROR,
                                CatalogIssue.Code.MISSING_CATALOG,
                                "服务缺少 ${ActionProtocol.ACTION_CATALOG} 目录元数据"
                            )
                        )
                    )
                    catalogResult = result
                    catalogCache[cacheKey] = result
                } else {
                    val parser = try {
                        serviceInfo.loadXmlMetaData(pm, ActionProtocol.ACTION_CATALOG)
                    } catch (e: Exception) {
                        null
                    }
                    if (parser == null) {
                        val result = CatalogLoadResult(
                            CatalogLoadStatus.CORRUPT,
                            null,
                            listOf(
                                CatalogIssue(
                                    CatalogIssue.Severity.ERROR,
                                    CatalogIssue.Code.MISSING_CATALOG,
                                    "无法读取操作目录 XML"
                                )
                            )
                        )
                        catalogResult = result
                        catalogCache[cacheKey] = result
                    } else {
                        val resources = try {
                            pm.getResourcesForApplication(appInfo)
                        } catch (e: Exception) {
                            null
                        }
                        if (resources == null) {
                            val result = CatalogLoadResult(
                                CatalogLoadStatus.CORRUPT,
                                null,
                                listOf(
                                    CatalogIssue(
                                        CatalogIssue.Severity.ERROR,
                                        CatalogIssue.Code.MISSING_CATALOG,
                                        "无法读取应用资源"
                                    )
                                )
                            )
                            catalogResult = result
                            catalogCache[cacheKey] = result
                        } else {
                            val resolver = AndroidResourceResolver.create(resources, packageName)
                            val parsed = try {
                                ActionCatalogParser.parse(parser, resolver)
                            } catch (e: Exception) {
                                CatalogLoadResult(
                                    CatalogLoadStatus.CORRUPT,
                                    null,
                                    listOf(
                                        CatalogIssue(
                                            CatalogIssue.Severity.ERROR,
                                            CatalogIssue.Code.MALFORMED_XML,
                                            e.message ?: "目录解析失败"
                                        )
                                    )
                                )
                            }
                            catalogResult = parsed
                            catalogCache[cacheKey] = parsed
                        }
                    }
                }
            }
            catalogResult?.issues?.let { issues += it }
        }

        val androidLabel = runCatching { appInfo.loadLabel(pm).toString() }.getOrDefault(packageName)
        val declaredLabel = catalogResult?.catalog?.appLabel?.takeIf { it.isNotBlank() }
        val appLabel = declaredLabel ?: androidLabel
        val description = catalogResult?.catalog?.description

        return DiscoveredProvider(
            packageName = packageName,
            appLabel = appLabel,
            description = description,
            userId = user,
            versionCode = versionCode,
            signerDigest = signing.first,
            signerHistory = signing.second,
            services = components,
            conflict = conflict,
            catalogResult = catalogResult,
            issues = issues
        )
    }

    private fun extractSigning(
        packageInfo: android.content.pm.PackageInfo
    ): Pair<String, Set<String>> {
        val signingInfo = packageInfo.signingInfo
        val current = signingInfo?.apkContentsSigners?.map { sha256(it.toByteArray()) }.orEmpty()
        val history = signingInfo?.signingCertificateHistory?.map { sha256(it.toByteArray()) }.orEmpty()
        val currentDigests = current.ifEmpty { history.takeLast(1) }
        val combinedCurrent = currentDigests.sorted().joinToString("+")
        val all = linkedSetOf<String>()
        all += combinedCurrent
        all += currentDigests
        all += history
        return combinedCurrent to all
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** Returns true when the saved signing identity still belongs to the provider, including key rotation. */
    fun identityMatches(savedSignature: String, provider: DiscoveredProvider): Boolean =
        savedSignature.isNotBlank() &&
            (savedSignature == provider.signerDigest || savedSignature in provider.signerHistory)
}
