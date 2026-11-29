package com.callinterpreter.core

import java.text.Normalizer

data class OfflinePhrase(val id:String,val category:String,val texts:Map<String,String>,val imported:Boolean=false)
object OfflinePhrases {
    val languages=listOf("en","es","fr","de","it","pt")
    private fun phrase(id:String,category:String,vararg texts:String)=OfflinePhrase(id,category,languages.zip(texts.toList()).toMap())
    val builtIn=listOf(
        phrase("1","greeting","Hello.","Hola.","Bonjour.","Hallo.","Ciao.","Olá."),
        phrase("2","greeting","Good morning.","Buenos días.","Bonjour.","Guten Morgen.","Buongiorno.","Bom dia."),
        phrase("3","greeting","Thank you.","Gracias.","Merci.","Danke.","Grazie.","Obrigado."),
        phrase("4","greeting","Goodbye.","Adiós.","Au revoir.","Auf Wiedersehen.","Arrivederci.","Adeus."),
        phrase("5","clarification","Could you repeat that?","¿Podrías repetirlo?","Pourriez-vous répéter ?","Könnten Sie das wiederholen?","Potresti ripetere?","Poderia repetir?"),
        phrase("6","clarification","Please speak more slowly.","Por favor, habla más despacio.","Veuillez parler plus lentement.","Bitte sprechen Sie langsamer.","Parla più lentamente, per favore.","Por favor, fale mais devagar."),
        phrase("7","clarification","I do not understand.","No entiendo.","Je ne comprends pas.","Ich verstehe nicht.","Non capisco.","Não compreendo."),
        phrase("8","clarification","Could you write that down?","¿Podrías escribirlo?","Pourriez-vous l'écrire ?","Könnten Sie das aufschreiben?","Potresti scriverlo?","Poderia escrever isso?"),
        phrase("9","clarification","I am using a translator.","Estoy usando un traductor.","J'utilise un traducteur.","Ich benutze einen Übersetzer.","Sto usando un traduttore.","Estou a usar um tradutor."),
        phrase("10","clarification","Please wait a moment.","Espera un momento, por favor.","Veuillez patienter un instant.","Bitte warten Sie einen Moment.","Aspetta un momento, per favore.","Aguarde um momento, por favor."),
        phrase("11","clarification","Could you confirm the details?","¿Podrías confirmar los detalles?","Pourriez-vous confirmer les détails ?","Könnten Sie die Einzelheiten bestätigen?","Potresti confermare i dettagli?","Poderia confirmar os detalhes?"),
        phrase("12","clarification","I need to check first.","Necesito comprobarlo primero.","Je dois d'abord vérifier.","Ich muss das zuerst überprüfen.","Devo prima controllare.","Preciso de verificar primeiro."),
        phrase("13","clarification","Could you explain what you mean?","¿Podrías explicar qué quieres decir?","Pourriez-vous expliquer ce que vous voulez dire ?","Könnten Sie erklären, was Sie meinen?","Potresti spiegare cosa intendi?","Poderia explicar o que quer dizer?"),
        phrase("14","clarification","Could you speak a little more slowly?","¿Podrías hablar un poco más despacio?","Pourriez-vous parler un peu plus lentement ?","Könnten Sie etwas langsamer sprechen?","Potresti parlare un po' più lentamente?","Poderia falar um pouco mais devagar?"),
        phrase("15","clarification","How can I help?","¿En qué puedo ayudar?","Comment puis-je vous aider ?","Wie kann ich helfen?","Come posso aiutarti?","Como posso ajudar?"),
        phrase("16","travel","Where is the station?","¿Dónde está la estación?","Où est la gare ?","Wo ist der Bahnhof?","Dov'è la stazione?","Onde fica a estação?"),
        phrase("17","travel","Where is the airport?","¿Dónde está el aeropuerto?","Où est l'aéroport ?","Wo ist der Flughafen?","Dov'è l'aeroporto?","Onde fica o aeroporto?"),
        phrase("18","travel","Where is the bathroom?","¿Dónde está el baño?","Où sont les toilettes ?","Wo ist die Toilette?","Dov'è il bagno?","Onde fica a casa de banho?"),
        phrase("19","travel","I need a taxi.","Necesito un taxi.","J'ai besoin d'un taxi.","Ich brauche ein Taxi.","Ho bisogno di un taxi.","Preciso de um táxi."),
        phrase("20","travel","Is this the right train?","¿Es este el tren correcto?","Est-ce le bon train ?","Ist das der richtige Zug?","È questo il treno giusto?","Este é o comboio certo?"),
        phrase("21","money","How much does it cost?","¿Cuánto cuesta?","Combien cela coûte-t-il ?","Wie viel kostet das?","Quanto costa?","Quanto custa?"),
        phrase("22","money","Could you confirm the total and currency?","¿Podrías confirmar el total y la moneda?","Pourriez-vous confirmer le total et la devise ?","Könnten Sie den Gesamtbetrag und die Währung bestätigen?","Potresti confermare il totale e la valuta?","Poderia confirmar o total e a moeda?"),
        phrase("23","money","I need to review the details before deciding.","Necesito revisar los detalles antes de decidir.","Je dois vérifier les détails avant de décider.","Ich muss die Einzelheiten prüfen, bevor ich entscheide.","Devo esaminare i dettagli prima di decidere.","Preciso de rever os detalhes antes de decidir."),
        phrase("24","money","Could you repeat the amount?","¿Podrías repetir el importe?","Pourriez-vous répéter le montant ?","Könnten Sie den Betrag wiederholen?","Potresti ripetere l'importo?","Poderia repetir o montante?"),
        phrase("25","schedule","Could you confirm the exact date and time?","¿Podrías confirmar la fecha y hora exactas?","Pourriez-vous confirmer la date et l'heure exactes ?","Könnten Sie das genaue Datum und die Uhrzeit bestätigen?","Potresti confermare la data e l'ora esatte?","Poderia confirmar a data e a hora exatas?"),
        phrase("26","schedule","I need to check my availability first.","Necesito comprobar primero mi disponibilidad.","Je dois d'abord vérifier mes disponibilités.","Ich muss zuerst prüfen, ob ich Zeit habe.","Devo prima verificare la mia disponibilità.","Preciso de verificar primeiro a minha disponibilidade."),
        phrase("27","schedule","Could you repeat the schedule?","¿Podrías repetir el horario?","Pourriez-vous répéter les horaires ?","Könnten Sie den Zeitplan wiederholen?","Potresti ripetere l'orario?","Poderia repetir o horário?"),
        phrase("28","security","I cannot share security credentials.","No puedo compartir credenciales de seguridad.","Je ne peux pas partager d'identifiants de sécurité.","Ich kann keine Sicherheitszugangsdaten weitergeben.","Non posso condividere credenziali di sicurezza.","Não posso partilhar credenciais de segurança."),
        phrase("29","security","Could you explain why you need that?","¿Podrías explicar por qué lo necesitas?","Pourriez-vous expliquer pourquoi vous en avez besoin ?","Könnten Sie erklären, warum Sie das benötigen?","Potresti spiegare perché ne hai bisogno?","Poderia explicar por que precisa disso?"),
        phrase("30","security","I need to verify this through an official channel.","Necesito verificarlo por un canal oficial.","Je dois vérifier cela par un canal officiel.","Ich muss das über einen offiziellen Kanal überprüfen.","Devo verificarlo attraverso un canale ufficiale.","Preciso de verificar isto através de um canal oficial."),
        phrase("31","help","I need help.","Necesito ayuda.","J'ai besoin d'aide.","Ich brauche Hilfe.","Ho bisogno di aiuto.","Preciso de ajuda."),
        phrase("32","help","Please call emergency services.","Por favor, llama a los servicios de emergencia.","Veuillez appeler les services d'urgence.","Bitte rufen Sie den Notdienst.","Chiama i servizi di emergenza, per favore.","Por favor, ligue para os serviços de emergência."),
        phrase("33","help","I need a doctor.","Necesito un médico.","J'ai besoin d'un médecin.","Ich brauche einen Arzt.","Ho bisogno di un medico.","Preciso de um médico.")
    )
    private fun norm(text:String)=Normalizer.normalize(text.trim(),Normalizer.Form.NFC)
    /** Exact matching only: no fuzzy replacement of negation, names or amounts. */
    fun exact(text:String,from:String,to:String,extra:List<OfflinePhrase> = emptyList()):String?{
        if(text.isBlank())return null
        if(from==to)return text
        val matches=(builtIn+extra).filter{it.texts[from]?.let(::norm)==norm(text)}
            .mapNotNull{it.texts[to]}.distinct()
        return matches.singleOrNull()
    }
    fun search(query:String,from:String,to:String,extra:List<OfflinePhrase> = emptyList()):List<OfflinePhrase>{
        val needle=norm(query)
        return (builtIn+extra).filter{from in it.texts && to in it.texts &&
            (needle.isBlank()||it.texts.getValue(from).contains(needle,ignoreCase=true)||it.texts.getValue(to).contains(needle,ignoreCase=true))}
    }
    /** TSV: from-tag, to-tag, source phrase, translated phrase. Strict UTF-8 is checked at import. */
    fun parseTsv(text:String):List<OfflinePhrase>{
        require(text.length<=65536)
        val lines=text.lineSequence().filter{it.isNotBlank()&&!it.startsWith("#")}.toList()
        require(lines.size in 1..250)
        val tags=Languages.all.map{it.tag}.toSet()
        return lines.mapIndexed{i,line->
            val cols=line.split('\t')
            require(cols.size==4)
            val (from,to,a,b)=cols
            require(from in tags&&to in tags&&from!=to)
            require(a.isNotBlank()&&b.isNotBlank()&&a.length<=240&&b.length<=240)
            require((a+b).none{it.isISOControl()||it=='\u202e'||it=='\u202d'||it in '\u2066'..'\u2069'})
            OfflinePhrase("import-"+i,"custom",mapOf(from to a.trim(),to to b.trim()),true)
        }
    }
}
