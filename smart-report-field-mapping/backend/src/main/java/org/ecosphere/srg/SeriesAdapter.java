package org.ecosphere.srg;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import static org.ecosphere.srg.Inputs.*;
import static org.ecosphere.srg.Problem.require;

/** Labeled, already-computed series with a common time axis and explicit ownership. */
final class SeriesAdapter implements ModelAdapter {
    private final String name, currency;
    private final List<String> periods = new ArrayList<>();
    private final Map<Actor, List<Row>> data = new LinkedHashMap<>();

    SeriesAdapter(JsonNode root) {
        name = str(root, "name");
        currency = token(root, "currency");
        require(currency.matches("[A-Z]{3}"), "Use a three-letter currency code.");
        for (var p : array(root, "periods", 24)) {
            require(p.isTextual() && p.textValue().matches("[A-Za-z0-9][A-Za-z0-9 /.-]{0,23}")
                    && !periods.contains(p.textValue()), "Use distinct short period labels.");
            periods.add(p.textValue());
        }
        require(!periods.isEmpty(), "Add at least one period.");
        Set<String> ids = new HashSet<>();
        for (var a : array(root, "participants", ReportLimits.PARTICIPANTS)) {
            String id = token(a,"id");
            require(ids.add(id), "Participant IDs must be unique.");
            var actor = new Actor(id, str(a,"name"), str(a,"role"), "");
            List<Row> rows = new ArrayList<>();
            Set<String> properties = new HashSet<>();
            for (var m : array(a,"metrics",60)) {
                String prop = token(m,"key"), unit = str(m,"unit");
                require(properties.add(prop), "Metric keys must be unique within each participant.");
                var values = array(m,"values",24);
                require(values.size()==periods.size(), "Each metric needs one number per period.");
                List<Cell> cells = new ArrayList<>();
                for (int i=0; i<values.size(); i++) {
                    cells.add(new Cell(id,prop,periods.get(i),"",formula(m),false,unit,number(values.get(i),false)));
                }
                rows.add(new Row(str(m,"label")+" ("+unit+")", cells));
            }
            require(!rows.isEmpty(), "Add at least one metric per participant.");
            data.put(actor,List.copyOf(rows));
        }
        require(!data.isEmpty(), "Add at least one participant.");
    }
    public String profile(){ return "series"; }
    public String name(){ return name; }
    public List<Actor> actors(){ return List.copyOf(data.keySet()); }
    public ReportView project(Set<String> selected){
        boolean full = selected.size()==data.size();
        var shown=actors().stream().filter(a->selected.contains(a.id())).toList();
        List<Table> tables=new ArrayList<>();
        for(var a:shown){
            var rows=data.get(a);
            if(!full) rows=rows.stream().map(r->new Row(r.label(),r.cells().stream().map(Cell::restricted).toList())).toList();
            tables.add(new Table(a.name(),periods,rows,a.id(),""));
        }
        String span=periods.size()==1?periods.getFirst():periods.getFirst()+" – "+periods.getLast();
        return new ReportView(full?name:"Selected participant report",currency,span,
            "Results from your file · values as given",shown,Map.of("metrics",tables));
    }
}
