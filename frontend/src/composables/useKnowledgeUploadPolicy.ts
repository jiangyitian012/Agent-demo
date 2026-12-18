import { ref } from 'vue';
import { getKnowledgeUploadPolicy } from '@/services/knowledge';
import type { KnowledgeUploadPolicy } from '@/types/knowledge';
/** 服务端没回答、也没配过时的默认上限，与后端的默认值一致。 */
export const DEFAULT_KNOWLEDGE_UPLOAD_POLICY: KnowledgeUploadPolicy = Object.freeze({
    maxFileBytes: 32 * 1024 * 1024,
    maxFileLabel: '32MB',
});
let cached: KnowledgeUploadPolicy | null = null;
let inflight: Promise<KnowledgeUploadPolicy | null> | null = null;
function labelOf(maxFileBytes: number) {
    if (maxFileBytes % (1024 * 1024) === 0) {
        return `${maxFileBytes / 1024 / 1024}MB`;
    }
    if (maxFileBytes % 1024 === 0) {
        return `${maxFileBytes / 1024}KB`;
    }
    return `${maxFileBytes}字节`;
}
/** 服务端的回答缺了上限、或者上限不是正数时，当作没取到。 */
function normalizePolicy(data?: Partial<KnowledgeUploadPolicy> | null): KnowledgeUploadPolicy | null {
    const maxFileBytes = Number(data?.maxFileBytes);
    if (!Number.isInteger(maxFileBytes) || maxFileBytes <= 0) {
        return null;
    }
    return { ...(data?.asyncPreview ? { asyncPreview: true } : {}), maxFileBytes, maxFileLabel: data?.maxFileLabel || labelOf(maxFileBytes) };
}
/**
 * 知识文件的上传限制。上限配置在服务端，上传前按它校验和提示，不在前端写死一个数：
 * 取到过一次以后一直沿用，不重复请求；没取到时用默认上限，并且下次打开上传时再试。
 */
export function useKnowledgeUploadPolicy() {
    const policy = ref<KnowledgeUploadPolicy>({ ...(cached ?? DEFAULT_KNOWLEDGE_UPLOAD_POLICY) });
    const policyLoading = ref(false);
    async function loadUploadPolicy(): Promise<KnowledgeUploadPolicy> {
        if (cached) {
            policy.value = { ...cached };
            return policy.value;
        }
        if (!inflight) {
            policyLoading.value = true;
            inflight = getKnowledgeUploadPolicy()
                .then(function (response) {
                return normalizePolicy(response.data);
            })
                .catch(function () {
                return null;
            })
                .then(function (fetched) {
                inflight = null;
                if (fetched) {
                    cached = fetched;
                }
                return fetched;
            });
        }
        try {
            const fetched = await inflight;
            if (fetched) {
                policy.value = { ...fetched };
            }
        }
        finally {
            policyLoading.value = false;
        }
        return policy.value;
    }
    return { policy, policyLoading, loadUploadPolicy };
}
