package br.com.confirmia.assistente.atendimento.agenda;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.EventoDaAgenda;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A queda entre gravar na agenda e responder (AG4, DG4.12, CAG4.10): na subida, o pedido em aberto (ou respondido sem envio) que já escreveu na agenda não é refeito à IA (outra volta
 * poderia escolher outro horário); o contato recebe a mensagem padrão do efeito, uma vez só, pela reserva {@code (evento, resposta_da_agenda)} e pelo envio sob o lock da conversa. O
 * efeito é achado pelo {@code agenda_json} do pedido ou, para a marcação, pelo compromisso com a mesma conversa e o mesmo {@code wa_msg_id} (a queda entre o commit e a gravação do
 * {@code agenda_json}). O pedido marcado "enviando" não passa por aqui: a resposta da IA já começou a sair.
 */
@Component
@NoPerfilAtendimento
public class RecuperacaoDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(RecuperacaoDaAgenda.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final PortaoDaAgenda portao;
	private final EnviosDaAgenda envios;
	private final ConsultasDaAgenda consultas;
	private final MensagemAoContatoDaAgenda contato;
	private final ChaveDoPedido chaves;
	private final JdbcClient jdbc;

	RecuperacaoDaAgenda(PortaoDaAgenda portao, EnviosDaAgenda envios, ConsultasDaAgenda consultas, MensagemAoContatoDaAgenda contato, ChaveDoPedido chaves,
			JdbcClient jdbc) {
		this.portao = portao;
		this.envios = envios;
		this.consultas = consultas;
		this.contato = contato;
		this.chaves = chaves;
		this.jdbc = jdbc;
	}

	/** True se o pedido tem efeito de escrita na agenda (então não se refaz à IA); a mensagem padrão sai agora, uma vez. Nunca lança. */
	public boolean recuperar(long pedidoDbId, long conversaId, long numeroId, java.util.function.BooleanSupplier podeEnviar) {
		try {
			if (!portao.valeParaCliente()) {
				return false;
			}
			Long eventoId = eventoDoEfeito(pedidoDbId, conversaId);
			if (eventoId == null) {
				return false;
			}
			EventoDaAgenda ev = envios.evento(eventoId).orElse(null);
			if (ev == null || texto(ev) == null) {
				return false;
			}
			// As conferências da subida (estado, lista "Não é cliente", mensagem nova): se não passam, o pedido não é refeito e nada é enviado
			if (!podeEnviar.getAsBoolean()) {
				return true;
			}
			String jid = jdbc.sql("SELECT jid FROM conversa WHERE id = ?").param(conversaId).query(String.class).optional().orElse(null);
			if (jid != null) {
				avisar(eventoId, numeroId, conversaId, jid);
			}
			return true;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: recuperação do pedido {} falhou ({})", pedidoDbId, falha.getClass().getSimpleName());
			return false;
		}
	}

	/** A última escrita real do laço (marcar, remarcar ou cancelar) vira a mensagem padrão ao contato; sem escrita real, nada. */
	void avisarUltimaEscrita(SessaoDaAgenda sessao) {
		var efeitos = sessao.efeitos();
		for (int i = efeitos.size() - 1; i >= 0; i--) {
			var e = efeitos.get(i);
			Object acao = e.get("acao");
			if (Boolean.TRUE.equals(e.get("simulado")) || !(e.get("evento_id") instanceof Number evento)
					|| !("marcar".equals(acao) || "remarcar".equals(acao) || "cancelar".equals(acao))) {
				continue;
			}
			avisar(evento.longValue(), sessao.numeroId(), sessao.conversaId(), sessao.jid());
			return;
		}
	}

	private void avisar(long eventoId, long numeroId, long conversaId, String jid) {
		EventoDaAgenda ev = envios.evento(eventoId).orElse(null);
		String texto = ev == null ? null : texto(ev);
		if (texto != null) {
			contato.enviar(eventoId, numeroId, conversaId, jid, EnviosDaAgenda.RESPOSTA_DA_AGENDA, texto);
		}
	}

	/** O evento da escrita não simulada do pedido: do {@code agenda_json}, ou da marcação com a chave do pedido. */
	private @Nullable Long eventoDoEfeito(long pedidoDbId, long conversaId) {
		String json = jdbc.sql("SELECT agenda_json FROM atendimento_pedido WHERE id = ?").param(pedidoDbId).query(String.class).optional().orElse(null);
		if (json != null) {
			JsonNode efeitos = JSON.readTree(json).path("efeitos");
			for (int i = efeitos.size() - 1; i >= 0; i--) {
				JsonNode e = efeitos.get(i);
				String acao = e.path("acao").asString();
				if (!e.path("simulado").asBoolean(false) && ("marcar".equals(acao) || "remarcar".equals(acao) || "cancelar".equals(acao))
						&& e.path("evento_id").isNumber()) {
					return e.path("evento_id").asLong();
				}
			}
		}
		var inicio = jdbc.sql("SELECT iniciado_em FROM atendimento_pedido WHERE id = ?").param(pedidoDbId).query(java.time.OffsetDateTime.class).optional()
				.orElse(null);
		// Só a marcação gravada depois do início deste pedido é dele: a de outro pedido (a mesma chave, numa retomada) não gera "Marcado" de novo
		return inicio == null ? null : envios.ultimoEventoDaMarcacao(conversaId, chaves.porId(pedidoDbId), inicio.toInstant()).orElse(null);
	}

	/** A mensagem padrão do efeito (DG4.12), com o compromisso como está. */
	private @Nullable String texto(EventoDaAgenda ev) {
		String horario = consultas.textoDoCompromisso(ev.compromisso());
		return switch (ev.tipo()) {
			case "criado" -> ev.compromisso().situacao() == Situacao.PENDENTE ? TextosDaAgenda.reservado(horario) : TextosDaAgenda.marcado(horario);
			case "remarcado" -> TextosDaAgenda.remarcado(horario);
			case "cancelado" -> TextosDaAgenda.cancelado(horario);
			// AG6: o "sim" à oferta da lista de espera aprovou o pendente (ou o deixou à espera da equipe, em sugere)
			case "aprovado" ->
				ev.compromisso().situacao() == Situacao.MARCADO || ev.compromisso().situacao() == Situacao.CONFIRMADO ? TextosDaAgenda.marcado(horario) : null;
			case "oferta_da_espera" -> ev.compromisso().situacao() == Situacao.PENDENTE ? TextosDaAgenda.reservado(horario) : null;
			default -> null;
		};
	}
}
