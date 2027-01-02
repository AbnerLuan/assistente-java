package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * Base dos testes do agente da agenda (AGD): a do grupo da AG7, mais um telefone que pode comandar pelo privado, a conversa de um cliente e o laço dos recados chamado na mão. Telefones sintéticos; a
 * Evolution, o transcritor e o modelo são os falsos do loopback.
 */
abstract class BaseDoAgente extends BaseDoGrupoDaAgenda {

	static final String DONA_TEL = "5542977770001";
	static final String DONA = DONA_TEL + SUFIXO;

	@Autowired
	protected LacoDosRecados lacoDosRecados;
	@Autowired
	protected RecadosDaAgenda recados;

	@BeforeEach
	void cadastrarADona() {
		semearAg("INSERT INTO agenda_aviso_telefone (id, agenda_id, telefone, criado_em, opera) VALUES (1, 1, '" + DONA_TEL + "', now(), true)");
	}

	/** Cada mensagem é escrita e chega dois segundos depois da anterior: uma confirmação sem citação só vale se for posterior à proposta. */
	@Override
	protected MvcResult postar(String instancia, Msg m) {
		relogio.avancar(Duration.ofSeconds(2));
		m.timestamp(relogio.instant().getEpochSecond());
		return super.postar(instancia, m);
	}

	protected void donaDiz(String texto) {
		postar("atend-a", msg(DONA).texto(texto));
		assentar();
	}

	/** O que o bot escreveu à dona. */
	protected List<String> aDona() {
		return aoTelefone(DONA_TEL);
	}

	protected String ultimaADona() {
		return aDona().getLast();
	}

	/** Uma mensagem de áudio curta cuja transcrição é {@code transcricao}. */
	protected void audioDiz(String jid, String participante, String transcricao) {
		evo.midia("bytes-do-audio".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		PonteDasFalsas.transcritorDevolver(transcricao);
		var m = msg(jid).audio(10);
		postar("atend-a", participante == null ? m : m.participant(participante));
		assentar();
	}

	/** Um cliente com conversa no número A e um compromisso ligado a ela (segunda 19/10, uma hora, com a Carla). */
	protected long clienteComHorario(long compromisso, String jid, String nome, int horaUtc) {
		long conversa = jdbc.sql("SELECT count(*) FROM conversa WHERE numero_id = ? AND jid = ?").params(numA, jid).query(Long.class).single() > 0
				? conversaId(numA, jid)
				: semearConversa(numA, jid, nome, "ia");
		marcadoNaSegunda(compromisso, nome, horaUtc);
		semearAg("UPDATE agenda_compromisso SET conversa_id = " + conversa + " WHERE id = " + compromisso);
		return conversa;
	}

	/** Voltas do laço com o relógio andando o bastante para o espaçamento entre as mensagens do número. */
	protected void enviarRecados() {
		for (int i = 0; i < 6; i++) {
			lacoDosRecados.voltarEmCadaCliente();
			vencer(200);
		}
		assentar();
	}

	protected String estadoDoRecado() {
		return jdbc.sql("SELECT estado FROM agenda_recado ORDER BY id DESC LIMIT 1").query(String.class).single();
	}

	protected long recadosComTexto() {
		return jdbc.sql("SELECT count(*) FROM agenda_recado WHERE texto IS NOT NULL").query(Long.class).single();
	}

	protected static Map<String, Object> recadoDeSegunda(String texto) {
		return Map.of("texto", texto, "data", "2026-10-19");
	}
}
