package dev.mangaflow.anime.cloud

import dev.mangaflow.anime.sources.animeHash

/** Only a digest is portable. Matching requires rediscovery by the independently signed-in local user. */
internal fun portableMediaKey(account: CloudAccount, file: CloudFile): String {
    require(file.accountId == account.id && !file.directory)
    return animeHash(listOf(account.kind.name, account.endpoint.trimEnd('/'), account.ownerId.ifBlank { account.username }, file.path,
        file.version, file.size?.toString().orEmpty()).joinToString("") { "${it.length}:$it" })
}
