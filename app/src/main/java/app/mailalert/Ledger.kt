package app.mailalert

import java.time.*

fun category(party:String):String {
    val name=party.lowercase()
    return when {
        listOf("swiggy","zomato","restaurant","cafe").any(name::contains)->"Food"
        listOf("grocery","mart","grocer","bigbasket").any(name::contains)->"Groceries"
        listOf("petrol","fuel","uber","railway","irctc","metro").any(name::contains)->"Travel"
        listOf("airtel","jio","electricity","water bill").any(name::contains)->"Utilities"
        listOf("netflix","spotify","prime video").any(name::contains)->"Subscriptions"
        listOf("hospital","pharmacy","medical").any(name::contains)->"Health"
        else -> "Other"
    }
}

fun Entry.localDate():LocalDate=Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
fun Entry.label()=bank+if(account.isBlank()) "" else " ••"+account
fun Entry.accountKey()="notify."+bank+"."+account
fun Entry.isCounted()=event!="Legacy" && event!="Ignored"

data class Totals(val income:Long,val spent:Long,val refunds:Long)
fun totals(rows:List<Entry>):Totals {
    var income=0L
    var spent=0L
    var refunds=0L
    for(e in rows.filter { it.isCounted() }){
        when {
            e.event=="Refund" -> refunds+=e.amount
            e.debit -> spent+=e.amount
            else -> income+=e.amount
        }
    }
    return Totals(income,spent,refunds)
}
fun matchedRefunds(rows:List<Entry>):Set<String>{
    val matched=mutableSetOf<String>()
    val debits=rows.filter { it.debit && it.ref.isNotEmpty() && it.isCounted() }.groupBy { listOf(it.ref,it.bank,it.account,it.amount.toString()) }
    for(e in rows.filter { it.event=="Refund" }){
        val original=debits[listOf(e.ref,e.bank,e.account,e.amount.toString())]?.singleOrNull() ?: continue
        if(original.time<=e.time && matched.add(original.id)) matched.add(e.id)
    }
    return matched
}
fun openHour(hour:Int,from:Int,to:Int)=when {
    from==to -> true
    from<to -> hour in from until to
    else -> hour>=from || hour<to
}
fun due(day:Int,date:LocalDate)=date.dayOfMonth==minOf(day,date.lengthOfMonth())

