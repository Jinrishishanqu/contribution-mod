package smoke;

import cn.contribution.raid.world.RaidConstruction;
import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import jdk.jfr.Recording;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** Disposable benchmark entrypoint. Uses real dedicated-server ticks in an empty marked save. */
public final class ArenaLoadProbe implements DedicatedServerModInitializer {
    private static final TicketType HOLD=new TicketType(TicketType.NO_TIMEOUT,TicketType.FLAG_LOADING);
    private final RaidLayout.Theme[] maps={RaidLayout.Theme.DEPOT,RaidLayout.Theme.GROVE,
        RaidLayout.Theme.ARCHIVE,RaidLayout.Theme.REEF,RaidLayout.Theme.DUNE,
        RaidLayout.Theme.BLOOM,RaidLayout.Theme.FORGE,RaidLayout.Theme.FROST};
    private final RaidConstruction queue=new RaidConstruction();
    private final Recording recording=new Recording();
    private final ChunkPos center=new ChunkPos(32,0);
    private CompletableFuture<RaidLayout> planned;
    private RaidGround ground;
    private int index,begin,clock;
    private boolean stopped;
    @Override public void onInitializeServer(){
        if(!Boolean.getBoolean("probe.raid.reuse"))throw new IllegalStateException("Use the isolated lab");
        recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(3));
        recording.enable("jdk.GarbageCollection");
        recording.enable("jdk.GCPhasePause");
        recording.enable("jdk.CPULoad").withPeriod(Duration.ofSeconds(1));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private void tick(MinecraftServer server){
        if(stopped||++clock<80)return;
        if(index==0&&clock==80){
            if(cn.contribution.raid.RaidEngine.current()==null||server.getPlayerCount()!=0)
                throw new IllegalStateException("Expected empty isolated raid");
            recording.start();
            server.overworld().getChunkSource().addTicketWithRadius(HOLD,center,11);
        }
        if(ground==null){
            if(planned==null){
                int current=index;
                planned=CompletableFuture.supplyAsync(()->RaidLayout.create(maps[current],808+current));
                return;
            }
            if(!planned.isDone())return;
            begin=clock;
            ground=new RaidGround(server.overworld(),1,planned.join());
            planned=null;
            queue.submit(ground,ex->{throw ex;});
        }
        queue.advance(System.nanoTime()+RaidConstruction.budget(server.getAverageTickTimeNanos()));
        if(!ground.ready())return;
        ground.open();
        System.out.println("REUSE_STEP "+maps[index]+" ticks="+(clock-begin+1)
            +" writes="+ground.changes()+" "+ground.constructionStats()
            +" tickAvgUs="+(server.getAverageTickTimeNanos()/1000));
        ground.close();
        ground=null;
        if(++index<maps.length)return;
        stopped=true;
        server.overworld().getChunkSource().removeTicketWithRadius(HOLD,center,11);
        try(recording){
            recording.stop();
            recording.dump(Path.of("arena.jfr"));
        }catch(Exception e){throw new IllegalStateException(e);}
        System.out.println("REUSE_PASS");
    }
}
