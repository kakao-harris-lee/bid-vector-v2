package bidvector.adapters.contract

import io.grpc.BindableService
import io.grpc.ManagedChannel
import io.grpc.Server
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder

internal class InProcessGrpcServer(
    private val namePrefix: String,
) {
    private var server: Server? = null
    private var channel: ManagedChannel? = null

    fun start(service: BindableService): ManagedChannel {
        val serverName = "$namePrefix-${System.nanoTime()}"
        server =
            InProcessServerBuilder
                .forName(serverName)
                .directExecutor()
                .addService(service)
                .build()
                .start()
        return InProcessChannelBuilder
            .forName(serverName)
            .directExecutor()
            .build()
            .also { channel = it }
    }

    fun shutdown() {
        channel?.shutdownNow()
        server?.shutdownNow()
    }
}
