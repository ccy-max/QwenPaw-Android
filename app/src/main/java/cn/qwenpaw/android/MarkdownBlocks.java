package cn.qwenpaw.android;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a markdown message into ordered prose/table blocks.
 *
 * <p>Tables need their own horizontally scrollable view, but they must stay where the author wrote
 * them. The previous splitter emitted every table as it was found and only appended the accumulated
 * prose at the end, which hoisted all tables to the top of the finished message.
 */
final class MarkdownBlocks {
    enum Kind { PROSE, TABLE }
    record Block(Kind kind,String text){}

    private MarkdownBlocks(){}

    static List<Block> split(String source){
        List<Block> blocks=new ArrayList<>();
        if(source==null||source.isEmpty())return blocks;
        StringBuilder prose=new StringBuilder();
        List<String> table=new ArrayList<>();
        boolean fence=false;
        for(String line:source.split("\n",-1)){
            String trimmed=line.trim();
            boolean fenceLine=trimmed.startsWith("```");
            boolean tableLine=!fence&&!fenceLine&&trimmed.startsWith("|")&&trimmed.endsWith("|")&&trimmed.length()>2;
            if(tableLine){table.add(line);continue;}
            if(!table.isEmpty()){emit(blocks,prose,table);table.clear();}
            prose.append(line).append('\n');
            if(fenceLine)fence=!fence;
        }
        if(!table.isEmpty())emit(blocks,prose,table);
        if(prose.length()>0)blocks.add(new Block(Kind.PROSE,prose.toString()));
        return blocks;
    }

    /** A lone pipe line is not a table; it goes back into the prose at its original position. */
    private static void emit(List<Block> blocks,StringBuilder prose,List<String> table){
        if(table.size()>=2){
            if(prose.length()>0){blocks.add(new Block(Kind.PROSE,prose.toString()));prose.setLength(0);}
            blocks.add(new Block(Kind.TABLE,String.join("\n",table)));
        }else prose.append(String.join("\n",table)).append('\n');
    }
}
