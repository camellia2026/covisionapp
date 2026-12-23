package cn.edu.sicnu.scnujw.core.wsl.auth

import cn.edu.sicnu.scnujw.core.wsl.WslSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 绑定页与前台服务之间的进程内状态。
 *
 * 服务负责真正收码/换码/落盘；页面只消费状态。页面被回收不影响服务，
 * 服务完成后即使页面不在，通知也会告诉用户结果。
 */
object WslBindBus {

    enum class Phase { Idle, Preparing, Waiting, Exchanging, Success, Failed }

    data class State(
        val phase: Phase = Phase.Idle,
        val authUrl: String? = null,
        /** 自动换码后的提示（例如「上次授权码已过期，已生成新的二维码」）。 */
        val notice: String? = null,
        val error: String? = null,
        val session: WslSession? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun set(value: State) {
        _state.value = value
    }

    fun update(block: (State) -> State) {
        _state.update(block)
    }

    fun reset() {
        _state.value = State()
    }
}
