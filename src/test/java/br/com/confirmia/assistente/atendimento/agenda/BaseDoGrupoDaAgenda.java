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
		String de = "2026-10-19T" + horaUtc + ":00:00Z";
		String ate = "2026-10-19T" + (horaUtc + 1) + ":00:00Z";
		semearAg("INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (" + id + ", 1, 1, '"
				+ nome.replace("'", "''") + "', '" + de + "', '" + ate + "', 'marcado', 'painel', now(), now())",
				"INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (" + id + ", 1, tstzrange('" + de + "', '" + ate + "', '[)'))");
		return id;
	}

	protected static Map<String, Object> resp(String texto, boolean pergunta) {
		return Map.of("texto", texto, "pergunta", pergunta);
	}
}
