package io.github.watervxv.mtpadphotos.ui.tutorial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

/**
 * 首次启动教程遮罩。
 *
 * 高亮框不再用写死的屏幕比例定位（旧实现引用的"顶部三个固定相册"等控件早已不在主界面，
 * 且比例定位在 edge-to-edge 沉浸模式下与实际窗口坐标存在偏差），改为由调用方传入
 * 真实控件在窗口坐标系中的 bounds（targets），镂空位置与被高亮的控件严格对齐。
 */
private data class TutorialStep(
    val title: String,
    val message: String,
    // 对应 targets 的 key；null 表示本步不做镂空高亮，仅居中显示气泡
    val targetKey: String?
)

private val steps = listOf(
    TutorialStep(
        title = "从这里开始",
        message = "点击任意相册，进入该相册的全屏轮播播放。",
        targetKey = "albumGrid"
    ),
    TutorialStep(
        title = "搜索内容",
        message = "在顶部搜索框按名称快速找到相册或照片。",
        targetKey = "search"
    ),
    TutorialStep(
        title = "进入设置",
        message = "轮播顺序、播放间隔、切换效果与缓存管理都在设置中调整。",
        targetKey = "settings"
    ),
    TutorialStep(
        title = "进入轮播后",
        message = "单击屏幕唤出操作栏：顶部是返回与详情，底部可切换播放顺序、打开缩略图列表直接跳转；再次单击空白处即回归纯净画面。",
        targetKey = null
    )
)

@Composable
fun TutorialOverlay(
    targets: Map<String, Rect>,
    onFinish: () -> Unit,
    onSkip: () -> Unit
) {
    var currentStepIndex by remember { mutableStateOf(0) }
    val step = steps[currentStepIndex]
    val isLast = currentStepIndex == steps.size - 1
    val targetRect = step.targetKey?.let { targets[it] }

    // 本 overlay 在窗口坐标系中的原点：把外部传入的窗口坐标 rect 平移到 overlay 局部坐标，
    // 与布局嵌套层级无关
    var originInWindow by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { originInWindow = it.boundsInWindow().topLeft }
    ) {
        // 遮罩 + 高亮镂空。
        // 必须开启 Offscreen 合成：BlendMode.Clear 直接画在窗口渲染目标上时会把窗口里
        // 已有内容连同遮罩一起擦掉，镂空处露出窗口背景色，表现为一块不透明的"异常矩形"；
        // 离屏 buffer 内先合成出真正的镂空，再整体叠加到内容上
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        ) {
            drawRect(color = Color.Black.copy(alpha = 0.75f))
            if (targetRect != null && targetRect.width > 0f && targetRect.height > 0f) {
                val local = targetRect.translate(-originInWindow)
                drawClearHole(local)
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.9f),
                    topLeft = local.topLeft,
                    size = local.size,
                    cornerRadius = CornerRadius(24f, 24f),
                    style = Stroke(width = 3.dp.toPx())
                )
            }
        }

        // 提示气泡：始终居中显示
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            TutorialBubble(
                step = step,
                stepNumber = currentStepIndex + 1,
                totalSteps = steps.size,
                isLast = isLast,
                onNext = {
                    if (isLast) onFinish()
                    else currentStepIndex++
                },
                onSkip = onSkip
            )
        }
    }
}

private fun DrawScope.drawClearHole(rect: Rect) {
    drawRoundRect(
        color = Color.Transparent,
        topLeft = rect.topLeft,
        size = rect.size,
        cornerRadius = CornerRadius(24f, 24f),
        blendMode = BlendMode.Clear
    )
}

@Composable
private fun TutorialBubble(
    step: TutorialStep,
    stepNumber: Int,
    totalSteps: Int,
    isLast: Boolean,
    onNext: () -> Unit,
    onSkip: () -> Unit
) {
    Column(
        modifier = Modifier
            .padding(32.dp)
            .width(360.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .padding(20.dp)
    ) {
        Text(
            text = step.title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = step.message,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
            style = MaterialTheme.typography.bodyLarge
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onSkip) {
                Text("跳过")
            }
            Text(
                text = "$stepNumber / $totalSteps",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onNext) {
                Text(if (isLast) "开始使用" else "下一步")
            }
        }
    }
}
