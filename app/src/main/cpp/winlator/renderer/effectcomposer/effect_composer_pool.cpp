#include "effect_composer_pool.hpp"

void DescriptorPoolBuffer::addNew(VkDevice device) {
    auto descriptorPool = std::make_shared<DescriptorPool>();
    descriptorPool->maxSize = 1024;
                
    VkDescriptorPoolSize descSizes[2];
    descSizes[0].type = VK_DESCRIPTOR_TYPE_SAMPLED_IMAGE;
    descSizes[0].descriptorCount = descriptorPool->maxSize;
    descSizes[1].type = VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
    descSizes[1].descriptorCount = descriptorPool->maxSize;
                
    VkDescriptorPoolCreateInfo createInfo{};
    createInfo.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    createInfo.pNext = nullptr;
    createInfo.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
    createInfo.maxSets = descriptorPool->maxSize;
    createInfo.poolSizeCount = 2;
    createInfo.pPoolSizes = descSizes;
                
    vkCreateDescriptorPool(device, &createInfo, nullptr, &descriptorPool->handle);
                
    pools.push_back(descriptorPool);
 }
 
DescriptorPool* DescriptorPoolBuffer::findFreePool(VkDevice device) {
    for (const auto& pool : pools) {
        if (!pool->isFull()) 
            return pool.get();
    }
               
    addNew(device);
    return pools.back().get();
}

DescriptorPool* DescriptorPoolBuffer::getPoolForSet(VkDescriptorSet descriptorSet) {
    auto it = bindedSets.find(descriptorSet);
    if (it == bindedSets.end())
        return nullptr;
                        
    return it->second;
}

void DescriptorPoolBuffer::addDescriptorBinding(VkDescriptorSet descriptorSet, DescriptorPool *pool) {
    bindedSets[descriptorSet] = pool;
}
                
void DescriptorPoolBuffer::removeDescriptorBinding(VkDescriptorSet descriptorSet) {
    bindedSets.erase(descriptorSet);
}
            
void DescriptorPoolBuffer::removeCurrent(VkDevice device) {
    auto descriptorPool = pools.back();
    pools.pop_back();
                
    vkDestroyDescriptorPool(device, descriptorPool->handle, nullptr);
}

void DescriptorPoolBuffer::clear(VkDevice device) {
    bindedSets.clear();
    
    for (auto& pool : pools)
        vkDestroyDescriptorPool(device, pool->handle, nullptr);
     
     pools.clear();
}