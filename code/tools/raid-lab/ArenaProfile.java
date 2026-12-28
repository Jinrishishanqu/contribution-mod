import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import jdk.jfr.consumer.RecordingFile;

/** Report only the isolated server's sampled Java methods during terrain writes, and GC pauses. */
class ArenaProfile {
    public static void main(String[] args)throws Exception {
        int sampled=0, sliced=0,pauses=0;
        long total=0,maximum=0;
        var leaves=new HashMap<String,Integer>();
        var calls=new HashMap<String,Integer>();
        try(var file=new RecordingFile(Path.of(args[0]))){
            while(file.hasMoreEvents()){
                var event=file.readEvent();
                if(event.getEventType().getName().equals("jdk.GCPhasePause")){
                    pauses++;
                    long t=event.getDuration().toMillis();
                    total+=t;
                    maximum=Math.max(maximum,t);
                    continue;
                }
                if(!event.getEventType().getName().equals("jdk.ExecutionSample"))continue;
                if(!"Server thread".equals(event.getThread("sampledThread").getJavaName()))continue;
                sampled++;
                var trace=event.getStackTrace();
                if(trace==null)continue;
                var names=trace.getFrames().stream().map(f->{
                    var method=f.getMethod();
                    String cls=method.getType().getName();
                    return cls.substring(cls.lastIndexOf('.')+1)+"."+method.getName();
                }).toList();
                int index=names.indexOf("FieldPrinter.advance");
                if(index<0)continue;
                sliced++;
                leaves.merge(names.getFirst(),1,Integer::sum);
                names.stream().limit(index).distinct().forEach(k->calls.merge(k,1,Integer::sum));
            }
        }
        System.out.println("samples="+sampled+" printSamples="+sliced+" gcPauses="+pauses+" totalMs="+total+" maxMs="+maximum);
        for(var table:java.util.List.of(leaves,calls)){
            table.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
                .limit(16).forEach(e->System.out.print(e+" "));
            System.out.println();
        }
    }
}
