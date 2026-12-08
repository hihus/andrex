package com.hrex.rexnative.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrex.rexnative.R
import com.hrex.rexnative.model.RexPort
import com.hrex.rexnative.state.AppViewModel
import kotlinx.coroutines.launch

@Composable
fun PortsSheet(
    viewModel: AppViewModel,
    sessionId: String,
    blockId: String,
    initialPorts: List<RexPort>,
    onOpenUrl: (String) -> Unit,
) {
    var ports by remember { mutableStateOf(initialPorts) }
    var loading by remember { mutableStateOf(initialPorts.isEmpty()) }
    val forwarded = remember { mutableStateMapOf<String, Int>() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sessionId, blockId) {
        viewModel.fetchPorts(sessionId, blockId) {
            ports = it
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.ports_title),
            color = RexColors.text,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        if (loading) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = RexColors.accent,
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ports_title), color = RexColors.textMuted, fontSize = 12.sp)
            }
        } else if (ports.isEmpty()) {
            Text(
                stringResource(R.string.no_ports),
                color = RexColors.textMuted,
                fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 14.dp),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
            ) {
                items(ports, key = { it.key }) { port ->
                    val localPort = forwarded[port.key]
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(RexColors.surfaceAlt)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Spacer(
                            Modifier
                                .size(7.dp)
                                .background(
                                    if (localPort != null) RexColors.green else RexColors.textFaint,
                                    CircleShape,
                                ),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${port.address}:${port.port}",
                                color = RexColors.text,
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                            )
                            port.pid?.let {
                                Text(
                                    "pid $it · ${port.protocol}",
                                    color = RexColors.textFaint,
                                    fontSize = 10.sp,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                        }
                        if (localPort != null) {
                            TextButton(
                                onClick = { onOpenUrl("http://127.0.0.1:$localPort") },
                            ) {
                                Text(stringResource(R.string.run_in_browser), fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = {
                                    viewModel.stopForward(port)
                                    forwarded.remove(port.key)
                                },
                            ) {
                                Text(
                                    stringResource(R.string.stop_forward),
                                    fontSize = 11.sp,
                                    color = RexColors.red,
                                )
                            }
                        } else {
                            Button(
                                onClick = {
                                    scope.launch {
                                        val local = viewModel.forwardPort(port) ?: return@launch
                                        forwarded[port.key] = local
                                        onOpenUrl("http://127.0.0.1:$local")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(stringResource(R.string.forward_and_open), fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
