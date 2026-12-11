package cn.qwenpaw.android;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a markdown message into ordered prose / table / code blocks.
 *
 * <p>Tables and fenced code need their own views (horizontal scrolling, a height cap), but they must
 * stay where the author wrote them. The previous splitter emitted every table as it was found and
 * only appended the accumulated prose at the end, which hoisted all tables to the top.
 */
final class MarkdownBlocks {
    enum Kind { PROSE, TABLE, CODE }
    /** {@code info} carries the fence language for CODE blocks and is empty otherwise. */
    record Block(Kind kind,String text,String info){
        Block(Kind kind,String text){this(kind,text,"");}
    }

    private MarkdownBlocks(){}

    static List<Block> split(String source){
        List<Block> blocks=new ArrayList<>();
        if(source==null||source.isEmpty())return blocks;
        StringBuilder prose=new StringBuilder();
        StringBuilder code=new StringBuilder();
        List<String> table=new ArrayList<>();
        boolean fence=false;
        String language="";
        for(String line:source.split("\n",-1)){
            String trimmed=line.trim();
            if(trimmed.startsWith("```")){
                if(!fence){
                    emit(blocks,prose,table);table.clear();
                    flushProse(blocks,prose);
                    fence=true;language=trimmed.substring(3).trim();code.setLength(0);
                }else{
                    blocks.add(new Block(Kind.CODE,code.toString(),language));
                    fence=false;language="";
                }
                continue;
            }
            if(fence){code.append(line).append('\n');continue;}
            boolean tableLine=trimmed.startsWith("|")&&trimmed.endsWith("|")&&trimmed.length()>2;
            if(tableLine){table.add(line);continue;}
            if(!table.isEmpty()){emit(blocks,prose,table);table.clear();}
            prose.append(line).append('\n');
        }
        // An unclosed fence (still streaming, or a malformed reply) still deserves the code card.
        if(fence)blocks.add(new Block(Kind.CODE,code.toString(),language));
        if(!table.isEmpty())emit(blocks,prose,table);
        if(prose.length()>0)blocks.add(new Block(Kind.PROSE,prose.toString()));
        return blocks;
    }

    private static void flushProse(List<Block> blocks,StringBuilder prose){
        if(prose.length()==0)return;
        blocks.add(new Block(Kind.PROSE,prose.toString()));
        prose.setLength(0);
    }

    /** Flushes prose before a structure block, then emits it. Single-line pipes stay prose. */
    private static void emit(List<Block> blocks,StringBuilder prose,List<String> table){
        if(table.size()>=2){
            if(prose.length()>0){blocks.add(new Block(Kind.PROSE,prose.toString()));prose.setLength(0);}
            blocks.add(new Block(Kind.TABLE,String.join("\n",table)));
        }else if(!table.isEmpty())prose.append(String.join("\n",table)).append('\n');
    }
}
