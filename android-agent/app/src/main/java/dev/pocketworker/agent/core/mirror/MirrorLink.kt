package dev.pocketworker.agent.core.mirror

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import dev.pocketworker.agent.R
import dev.pocketworker.agent.core.network.RelayApi
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

internal object MirrorRtc {
    val egl: EglBase by lazy { EglBase.create() }
    private var initialized = false
    @Synchronized fun initialize(context: Context) {
        if (!initialized) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
            initialized = true
        }
    }
    fun factory(context: Context): PeerConnectionFactory {
        initialize(context)
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext,true,true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext)).createPeerConnectionFactory()
    }
}

private class Description : SdpObserver {
    val created = CompletableDeferred<SessionDescription>()
    val applied = CompletableDeferred<Unit>()
    override fun onCreateSuccess(value: SessionDescription) { created.complete(value) }
    override fun onSetSuccess() { applied.complete(Unit) }
    override fun onCreateFailure(message: String) { created.completeExceptionally(IllegalStateException("SDP create")) }
    override fun onSetFailure(message: String) { applied.completeExceptionally(IllegalStateException("SDP apply")) }
}

private fun servers(list: JSONArray): List<PeerConnection.IceServer> = (0 until list.length()).map { index ->
    val entry = list.getJSONObject(index)
    val urls = entry.getJSONArray("urls")
    PeerConnection.IceServer.builder((0 until urls.length()).map(urls::getString))
        .setUsername(entry.optString("username")).setPassword(entry.optString("credential")).createIceServer()
}

private val signaling = OkHttpClient.Builder().retryOnConnectionFailure(false).pingInterval(45,TimeUnit.SECONDS).build()

internal class MirrorLink(private val context: Context, private val api: RelayApi, private val device: String,
                          private val consent: Intent? = null, private val sink: VideoSink? = null) {
    private val ended = CompletableDeferred<Int>()
    private val gathered = CompletableDeferred<Unit>()
    private val firstCandidate=CompletableDeferred<Unit>()
    private val candidates=java.util.concurrent.CopyOnWriteArrayList<String>()
    private val connected = CompletableDeferred<Unit>()
    private var peer: PeerConnection? = null
    private var source: VideoSource? = null
    private var texture: SurfaceTextureHelper? = null
    private var capturer: ScreenCapturerAndroid? = null
    private var track: VideoTrack? = null
    private val sizeChanges = Channel<Pair<Int,Int>>(Channel.CONFLATED)
    private val observer = object : PeerConnection.Observer {
        override fun onConnectionChange(state: PeerConnection.PeerConnectionState) {
            when (state) {
                PeerConnection.PeerConnectionState.CONNECTED -> connected.complete(Unit)
                PeerConnection.PeerConnectionState.DISCONNECTED, PeerConnection.PeerConnectionState.FAILED -> ended.complete(R.string.mirror_network)
                else -> Unit
            }
        }
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) {
            if (state == PeerConnection.IceGatheringState.COMPLETE) gathered.complete(Unit)
        }
        override fun onTrack(transceiver: RtpTransceiver) {
            if (sink != null) (transceiver.receiver.track() as? VideoTrack)?.addSink(sink)
        }
        override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceCandidate(candidate: IceCandidate) {
            if(candidate.sdpMLineIndex==0 && candidate.sdp.startsWith("candidate:") && candidates.size<40) {
                candidates.addIfAbsent("a="+candidate.sdp.trim())
                firstCandidate.complete(Unit)
            }
        }
        override fun onIceCandidatesRemoved(candidates: Array<IceCandidate>) = Unit
        override fun onAddStream(stream: MediaStream) = Unit
        override fun onRemoveStream(stream: MediaStream) = Unit
        override fun onDataChannel(channel: DataChannel) { ended.complete(R.string.mirror_network) }
        override fun onRenegotiationNeeded() = Unit
    }

    private fun size(width: Int, height: Int): Pair<Int,Int> {
        val factor = minOf(1f,960f / maxOf(width,height).coerceAtLeast(1))
        return maxOf(2,(width*factor/2).roundToInt()*2) to maxOf(2,(height*factor/2).roundToInt()*2)
    }

    fun resize(width: Int,height: Int) { if (width>0 && height>0) sizeChanges.trySend(size(width,height)) }

    private fun startCapture(factory: PeerConnectionFactory, grant: Intent) {
        val video = factory.createVideoSource(true).also { source=it }
        val helper = requireNotNull(SurfaceTextureHelper.create("PocketWorkerScreen",MirrorRtc.egl.eglBaseContext)).also { texture=it }
        val capture = ScreenCapturerAndroid(grant,object : MediaProjection.Callback() {
            override fun onStop() { ended.complete(R.string.mirror_ended) }
            override fun onCapturedContentResize(width: Int,height: Int) { resize(width,height) }
        }).also { capturer=it }
        capture.initialize(helper,context.applicationContext,video.capturerObserver)
        val metrics=context.resources.displayMetrics
        val (w,h)=size(metrics.widthPixels,metrics.heightPixels)
        video.adaptOutputFormat(w,h,15)
        capture.startCapture(w,h,15)
        track=factory.createVideoTrack("screen",video)
    }

    private suspend fun negotiate(ws: WebSocket, factory: PeerConnectionFactory, msg: JSONObject) {
        val type=msg.getString("type")
        val connection: PeerConnection
        if (type == "ready") {
            check(peer == null)
            val config=PeerConnection.RTCConfiguration(servers(msg.getJSONArray("iceServers")))
            config.sdpSemantics=PeerConnection.SdpSemantics.UNIFIED_PLAN
            connection=requireNotNull(factory.createPeerConnection(config,observer))
            peer=connection
            val local=track ?: return
            connection.addTransceiver(local,RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.SEND_ONLY))
        } else {
            connection=requireNotNull(peer)
            val expected=if(consent==null) "offer" else "answer"
            check(type==expected)
            val remote=Description()
            connection.setRemoteDescription(remote,SessionDescription(SessionDescription.Type.fromCanonicalForm(type),msg.getString("sdp")))
            remote.applied.await()
            if(type=="answer") return
        }
        val create=Description()
        if(consent != null) connection.createOffer(create,MediaConstraints()) else connection.createAnswer(create,MediaConstraints())
        val local=Description()
        connection.setLocalDescription(local,create.created.await())
        local.applied.await()
        withTimeoutOrNull(6500) {gathered.await()}
        if(candidates.isEmpty() && !connection.localDescription.description.contains("a=candidate:")) {
            withTimeoutOrNull(4500) { firstCandidate.await() }
        }
        val description=connection.localDescription
        val lines=description.description.lineSequence().filter {it.isNotEmpty() && it!="a=end-of-candidates"}.toMutableList()
        for(candidate in candidates) if(candidate !in lines) lines+=candidate
        if(lines.none{it.startsWith("a=candidate:")}) {
            val media=lines.filter {it.startsWith("m=") || it in setOf("a=sendonly","a=inactive","a=recvonly")}
            android.util.Log.w("PocketWorkerMirror","ICE has no route; media="+media+" gathering="+connection.iceGatheringState())
            error("No ICE candidate")
        }
        val sdp=lines.joinToString("\r\n",postfix="\r\n")
        check(ws.send(JSONObject().put("type",description.type.canonicalForm()).put("sdp",sdp).toString()))
    }

    suspend fun run(status: (Int)->Unit): Int = withContext(Dispatchers.IO) {
        val worker=consent!=null
        val role=if(worker) "worker" else "controller"
        val origin=api.base
        val token=api.access(role,origin,personalViewer=!worker)
        val access=JSONObject(api.store.get("relay."+role))
        require(if(worker) access.getString("deviceId")==device else !access.has("deviceId") || access.getString("deviceId")==device)
        val expires=access.getLong("expires_at")
        val route="/v1/"+role+"/mirror"+if(worker) "" else "?device="+java.util.UUID.fromString(device)
        val request=Request.Builder().url(origin.replaceFirst("https://","wss://")+route).header("Authorization","Bearer "+token).build()
        val frames=Channel<JSONObject>(6)
        val factory=MirrorRtc.factory(context)
        var socket: WebSocket?=null
        try {
            if(consent!=null) startCapture(factory,consent)
            val ws=signaling.newWebSocket(request,object : WebSocketListener() {
                override fun onMessage(ws:WebSocket,text:String) {
                    if(text.length>49152 || runCatching { frames.trySend(JSONObject(text)).isSuccess }.getOrDefault(false)==false)
                        ended.complete(R.string.mirror_network)
                }
                override fun onClosing(ws:WebSocket,code:Int,reason:String) { ws.close(1000,null);ended.complete(R.string.mirror_ended) }
                override fun onClosed(ws:WebSocket,code:Int,reason:String) { ended.complete(R.string.mirror_ended) }
                override fun onFailure(ws:WebSocket,t:Throwable,response:Response?) {
                    ended.complete(if(response?.code==409) R.string.mirror_busy else R.string.mirror_network)
                }
            }).also { socket=it }
            coroutineScope {
                val negotiation=launch {
                    fun timer(at:Long)=launch { delay((at-System.currentTimeMillis()).coerceAtLeast(1));ended.complete(R.string.mirror_ended) }
                    timer(expires)
                    val waiting=launch { delay(120_000);ended.complete(R.string.mirror_wait_expired) }
                    launch { connected.await();status(R.string.mirror_live) }
                    launch {
                        var previous:Pair<Int,Int>?=null
                        for (next in sizeChanges) if(next!=previous) {
                            previous=next
                            source?.adaptOutputFormat(next.first,next.second,15)
                            capturer?.changeCaptureFormat(next.first,next.second,15)
                        }
                    }
                    try {
                        for(msg in frames) {
                            val kind=msg.optString("type")
                            if(kind=="waiting") { status(if(worker) R.string.mirror_wait_viewer else R.string.mirror_wait_worker);continue }
                            if(kind=="ready") {
                                waiting.cancel()
                                timer(minOf(expires,msg.getLong("expires")))
                                launch { if(withTimeoutOrNull(28_000){connected.await()}==null) ended.complete(R.string.mirror_network) }
                                status(R.string.mirror_connecting)
                            }
                            negotiate(ws,factory,msg)
                        }
                    } catch(e:CancellationException) { throw e } catch(e:Exception) {
                        val line=e.stackTrace.firstOrNull {it.className.startsWith("dev.pocketworker.agent.core.mirror")}?.lineNumber
                        android.util.Log.w("PocketWorkerMirror","Negotiation stopped (" + e.javaClass.simpleName + " at " + line + ")")
                        ended.complete(R.string.mirror_network)
                    }
                }
                try { ended.await() } finally { negotiation.cancelAndJoin() }
            }
        } finally {
            socket?.close(1000,"sharing ended")
            frames.cancel()
            sizeChanges.cancel()
            runCatching { capturer?.stopCapture() }
            peer?.dispose()
            track?.dispose()
            capturer?.dispose()
            source?.dispose()
            texture?.dispose()
            factory.dispose()
        }
    }
}
