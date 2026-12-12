package br.com.confirmia.assistente.atendimento.agenda;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;

/**
 * Base dos testes da AG7 (a equipe pelo WhatsApp): a agenda da AG4 com o grupo interno do número A apontado para {@code GRUPO_INTERNO} e uma Carla com um compromisso. O modelo é a nuvem
 * falsa (roteiros de ferramentas); a Evolution é a falsa do loopback: nenhum WhatsApp real. O "agora" é sexta 16/10/2026 14:30 em São Paulo.
 */
public abstract class BaseDoGrupoDaAgenda extends BaseDaAgendaNaIa {

	protected static final String MEMBRO = "5542988880001@s.whatsapp.net";

	@BeforeEach
	void apontarOGrupo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
	}

	/**
	 * Espera o fim do tratamento das mensagens postadas: nenhum evento da caixa do webhook ainda {@code recebido} (a caixa grava antes do 200 e
	 * marca {@code tratado} só depois do laço, do envio ao grupo e do fim do lock). O lock sozinho não prova nada: o laço do comando roda antes de
	 * pegar o lock de envio, e a vaga da conversa só nasce depois da fila do webhook. Um evento que falha e fica {@code recebido} não trava o teste
	 * (a espera acaba no prazo e as asserções dele decidem).
	 */
	@Override
	protected void assentar() {
		long limite = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
		while (System.nanoTime() < limite
				&& jdbc.sql("SELECT count(*) FROM webhook_evento WHERE estado = 'recebido'").query(Long.class).single() > 0) {
			dormir(10);
		}
		super.assentar();
	}

	/** Uma mensagem do grupo da equipe, de um membro, e a espera até o processamento assentar. */
	protected void equipeDiz(String texto) {
		postar("atend-a", msg(GRUPO_INTERNO).participant(MEMBRO).texto(texto));
		assentar();
	}

	/** O que o bot escreveu no grupo. */
	protected List<String> aoGrupo() {
		return envios().stream().filter(e -> GRUPO_INTERNO.equals(e.number())).map(Enviado::text).toList();
	}

	protected long comandos() {
		return contarDaAgenda("agenda_comando");
	}

	protected String desfechoDoUltimo() {
		return jdbc.sql("SELECT desfecho FROM agenda_comando ORDER BY id DESC LIMIT 1").query(String.class).single();
	}

	/** Um compromisso futuro marcado (sexta 17/10 não: segunda 19/10 10:00). */
	protected long marcadoNaSegunda(long id, String nome) {
		return marcadoNaSegunda(id, nome, 13);
	}

	/** O mesmo, às {@code horaUtc} UTC (uma hora de duração). */
	protected long marcadoNaSegunda(long id, String nome, int horaUtc) {
		return marcadoEm(id, nome, "2026-10-19", horaUtc);
	}

	/** Um compromisso marcado em {@code dia} (AAAA-MM-DD) às {@code horaUtc} UTC, com uma hora e a Carla. */
	protected long marcadoEm(long id, String nome, String dia, int horaUtc) {
		String de = dia + "T" + String.format("%02d", horaUtc) + ":00:00Z";
		String ate = dia + "T" + String.format("%02d", horaUtc + 1) + ":00:00Z";
		semearAg(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES ("
						+ id + ", 1, 1, '"
						+ nome.replace("'", "''") + "', '" + de + "', '" + ate + "', 'marcado', 'painel', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (" + id + ", 1, tstzrange('" + de + "', '" + ate + "', '[)'))");
		return id;
	}

	protected static Map<String, Object> resp(String texto, boolean pergunta) {
		return Map.of("texto", texto, "pergunta", pergunta);
	}

	/** O que o bot escreveu a este telefone (privado). */
	protected List<String> aoTelefone(String telefone) {
		return envios().stream().filter(e -> e.number().startsWith(telefone)).map(Enviado::text).toList();
	}

	/** Uma resposta do grupo citando a mensagem {@code citadaId} (o texto citado vai no próprio payload). */
	protected void equipeResponde(String texto, String citadaId, String citadoTexto) {
		String json = "{\"event\":\"messages.upsert\",\"data\":{\"key\":{\"remoteJid\":\"" + GRUPO_INTERNO + "\",\"fromMe\":false,\"id\":\"RESP"
				+ System.nanoTime()
				+ "\",\"participant\":\"" + MEMBRO
				+ "\"},\"pushName\":\"Fulano\",\"messageType\":\"extendedTextMessage\",\"message\":{\"extendedTextMessage\":{\"text\":\"" + texto
				+ "\",\"contextInfo\":{\"stanzaId\":\"" + citadaId + "\",\"quotedMessage\":{\"conversation\":\"" + citadoTexto + "\"}}}}}}";
		postarJson("atend-a", json);
		assentar();
	}
}
