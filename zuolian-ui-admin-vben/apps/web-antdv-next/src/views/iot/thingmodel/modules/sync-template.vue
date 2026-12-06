<script lang="ts" setup>
import type { Ref } from 'vue';

import type { IotProductApi } from '#/api/iot/product/product';
import type { ThingModelApi } from '#/api/iot/thingmodel';

import { computed, inject, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { IOT_PROVIDE_KEY } from '@vben/constants';

import { Alert, message, Radio, RadioGroup, Spin, Tag } from 'antdv-next';

import {
  getThirdPartyModelTemplateList,
  syncThirdPartyModelTemplate,
} from '#/api/iot/thingmodel';

const emit = defineEmits(['success']);

const product = inject<Ref<IotProductApi.Product>>(IOT_PROVIDE_KEY.PRODUCT);

const templates = ref<ThingModelApi.ThirdPartyModelTemplate[]>([]);
const loading = ref(false);
const selectedKey = ref<string>();

/** 产品当前已选的模板；为空表示还没同步过，后端会回退按产品分类名匹配 */
const currentKey = computed(() => product?.value?.thirdPartyModelTemplate);

const [Modal, modalApi] = useVbenModal({
  async onConfirm() {
    const productId = product?.value?.id;
    if (!productId) {
      message.error('产品编号缺失，无法同步');
      return;
    }
    // 先取到局部常量再校验：ref.value 的类型收窄在跨函数调用后会失效
    const templateKey = selectedKey.value;
    if (!templateKey) {
      message.warning('请选择物模型模板');
      return;
    }
    modalApi.lock();
    try {
      const result = await syncThirdPartyModelTemplate({
        productId,
        templateKey,
      });
      // 关闭并提示；父组件收到 success 后刷新物模型列表
      await modalApi.close();
      emit('success');
      message.success(
        `已同步「${result.templateName}」：新增 ${result.createdCount} 个属性，当前共 ${result.totalCount} 个`,
      );
    } finally {
      modalApi.unlock();
    }
  },
  async onOpenChange(isOpen: boolean) {
    if (!isOpen) {
      return;
    }
    // 每次打开都重置选择，避免上一次的状态残留
    selectedKey.value = currentKey.value;
    loading.value = true;
    try {
      templates.value = await getThirdPartyModelTemplateList();
      // 产品还没选过模板时默认选中第一项，减少一次点击
      if (!selectedKey.value && templates.value.length > 0) {
        selectedKey.value = templates.value[0]?.key;
      }
    } finally {
      loading.value = false;
    }
  },
});
</script>

<template>
  <Modal class="w-2/5" title="同步物模型">
    <div class="mx-4">
      <Alert
        class="mb-3"
        type="info"
        show-icon
        message="同步只会补齐模板中缺失的属性；已存在的物模型原样保留，不会删除任何数据。"
      />
      <Alert
        v-if="!currentKey"
        class="mb-3"
        type="warning"
        show-icon
        message="该产品尚未选择模板，当前后端按产品分类名回退匹配；同步后改为使用你选择的模板。"
      />
      <Spin :spinning="loading">
        <RadioGroup v-model:value="selectedKey" class="w-full">
          <div
            v-for="item in templates"
            :key="item.key"
            class="mb-3 rounded border border-gray-200 p-3 dark:border-gray-700"
          >
            <Radio :value="item.key">
              <span class="font-medium">{{ item.name }}</span>
              <Tag class="ml-2" color="blue">
                {{ item.propertyCount }} 个属性
              </Tag>
              <Tag v-if="item.key === currentKey" color="green">当前使用</Tag>
            </Radio>
            <div class="mt-2 pl-6 text-xs text-gray-500">
              模板版本：{{ item.version }}
            </div>
            <div class="mt-2 flex flex-wrap gap-1 pl-6">
              <Tag
                v-for="identifier in item.identifiers"
                :key="identifier"
                size="small"
              >
                {{ identifier }}
              </Tag>
            </div>
          </div>
        </RadioGroup>
      </Spin>
    </div>
  </Modal>
</template>
