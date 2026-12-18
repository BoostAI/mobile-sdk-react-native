package com.boostai.reactnative

import com.facebook.react.BaseReactPackage
import com.facebook.react.bridge.NativeModule
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.module.annotations.ReactModule
import com.facebook.react.module.model.ReactModuleInfo
import com.facebook.react.module.model.ReactModuleInfoProvider
import com.facebook.react.uimanager.ViewManager

/**
 * React Native Package for Boost.ai SDK (BaseReactPackage for new architecture compatibility)
 */
class BoostAIPackage : BaseReactPackage() {
    override fun getModule(name: String, reactContext: ReactApplicationContext): NativeModule? {
        return when (name) {
            BoostAIModule.NAME -> BoostAIModule(reactContext)
            else -> null
        }
    }

    override fun getReactModuleInfoProvider(): ReactModuleInfoProvider {
        val moduleList: Array<Class<out NativeModule?>> = arrayOf(BoostAIModule::class.java)
        val reactModuleInfoMap: MutableMap<String, ReactModuleInfo> = HashMap()

        for (moduleClass in moduleList) {
            val reactModule = moduleClass.getAnnotation(ReactModule::class.java) ?: continue
            val moduleInfo = ReactModuleInfo(
                reactModule.name,
                moduleClass.name,
                true,  // canOverrideExistingModule
                reactModule.needsEagerInit,
                reactModule.isCxxModule,
                true  // isTurboModule (new architecture enabled)
            )
            reactModuleInfoMap[reactModule.name] = moduleInfo
        }

        return ReactModuleInfoProvider { reactModuleInfoMap }
    }

    override fun createViewManagers(reactContext: ReactApplicationContext): List<ViewManager<*, *>> {
        return listOf(
            BoostAIChatViewManager(),
            BoostAIAvatarViewManager()
        )
    }
}
