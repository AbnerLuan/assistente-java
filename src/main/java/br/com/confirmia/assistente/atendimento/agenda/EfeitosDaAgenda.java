package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.CompromissoMudou;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.EventoDaAgenda;
import br.com.confirmia.assistente.agenda.ListaDeEspera;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.RecursoEscolhido;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.agenda.Tipo;
import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * Os efeitos de um evento da agenda fora da IA (AG4, DG4.7): o aviso ao grupo (DG4.16), a mensagem ao contato na aprovação e no vencimento (DG4.14), o {@code proximo_passo} e a linha do tempo
 * (DG4.17). Disparados pelo ouvinte de {@link CompromissoMudou} (numa thread à parte: nunca sob o lock da conversa de quem gravou) e pelo varredor de 60 s. Cada envio é reservado em
 * {@code agenda_envio} antes (no máximo um por evento e tipo) e a marca {@code efeitos_aplicados} vai por último: um efeito adiado (fora da janela) deixa o evento sem a marca para o varredor.
 * Estado só no banco (DA22). Nunca lança; o log leva só ids e a classe da exceção (CAG4.12).
 */
@Component
@NoPerfilAtendimento
public class EfeitosDaAgenda {

	private static final Logger log = LoggerFactory.getLogger(EfeitosDaAgenda.class);
	private static final int PAGINA_DO_VARREDOR = 100;
	private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	private final PortaoDaAgenda portao;
	private final EnviosDaAgenda envios;
	private final ConsultasDaAgenda consultas;
	private final AvisoAoGrupoDaAgenda grupo;
	private final MensagemAoContatoDaAgenda contato;
	private final RegistroNaConversaDaAgenda registro;
	private final FreiosDaAgenda freios;
	private final EstadoDaConversa estado;
	private final ConfigDoAtendimento configs;
	private final LocksDeConversa locks;
	private final JdbcClient jdbc;
	private final ContatosIgnorados ignorados;
	private final Clock relogio;

	EfeitosDaAgenda(PortaoDaAgenda portao, EnviosDaAgenda envios, ConsultasDaAgenda consultas, AvisoAoGrupoDaAgenda grupo, MensagemAoContatoDaAgenda contato,
			RegistroNaConversaDaAgenda registro, FreiosDaAgenda freios, EstadoDaConversa estado, ConfigDoAtendimento configs, LocksDeConversa locks,
			JdbcClient jdbc, Clock relogio, ContatosIgnorados ignorados) {
		this.portao = portao;
		this.envios = envios;
		this.consultas = consultas;
		this.grupo = grupo;
		this.contato = contato;
		this.registro = registro;
		this.freios = freios;
		this.estado = estado;
		this.configs = configs;
		this.locks = locks;
		this.jdbc = jdbc;
		this.ignorados = ignorados;
		this.relogio = relogio;
	}

	/** O ouvinte: sai da thread de quem gravou (que pode estar sob o lock da conversa) e aplica no cliente dele. */
	@EventListener
	void aoMudar(CompromissoMudou mudou) {
		try {
			Runnable tarefa = () -> aplicar(mudou.eventoId());
			EXECUTOR.execute(ContextoDoCliente.propagar(tarefa));
		}
		catch (RuntimeException falha) {
			// O varredor pega o evento: a queda entre o commit e o ouvinte é o caso dele
			log.error("Agenda: efeitos do evento {} não despachados ({})", mudou.eventoId(), falha.getClass().getSimpleName());
		}
	}

	/**
	 * A oferta aceita em modo sugere (AG6, DG6.5): o pendente fica à espera da equipe e o grupo recebe o aviso de aprovação pendente, como na AG4. Numa thread à parte (a chamada vem do laço de
	 * ferramentas da IA, sob o lock da conversa); a reserva do aviso é por evento, então repetir não duplica. Nunca lança.
	 */
	void avisarOfertaAceita(long compromissoId) {
		Runnable tarefa = () -> {
			try {
				if (!portao.valeParaCliente()) {
					return;
				}
				var visto = consultas.compromisso(compromissoId);
				Compromisso c = visto.compromisso();
				Long conversaId = c.conversaId();
				Long eventoId = envios.ultimoEventoDoCompromisso(compromissoId).orElse(null);
				if (conversaId == null || eventoId == null) {
					return;
				}
				Long numeroId = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional().orElse(null);
				if (numeroId == null) {
					return;
				}
				String servico = visto.servicoNome() == null ? "horário" : visto.servicoNome();
				grupo.avisarSe("pendente", eventoId, numeroId, TextosDaAgenda.avisoAguardando(servico, consultas.textoDoCompromisso(c), c.contatoNome()));
			}
			catch (java.util.concurrent.CancellationException cancelado) {
				throw cancelado;
			}
			catch (RuntimeException falha) {
				log.error("Agenda: aviso da oferta aceita {} não saiu ({})", compromissoId, falha.getClass().getSimpleName());
			}
		};
		try {
			EXECUTOR.execute(ContextoDoCliente.propagar(tarefa));
		}
		catch (RuntimeException falha) {
			log.error("Agenda: aviso da oferta aceita {} não despachado ({})", compromissoId, falha.getClass().getSimpleName());
		}
	}

	private record Conversa(long numeroId, String jid) {
	}

	/** Aplica os efeitos do evento; devolve se ficou completo (com a marca). */
	public boolean aplicar(long eventoId) {
		try {
			return aplicarSemProteger(eventoId);
		}
		catch (java.util.concurrent.CancellationException cancelado) {
			throw cancelado;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha nos efeitos do evento {} ({})", eventoId, falha.getClass().getSimpleName());
			return false;
		}
	}

	private boolean aplicarSemProteger(long eventoId) {
		if (!portao.valeParaCliente()) {
			return false;
		}
		EventoDaAgenda ev = envios.evento(eventoId).orElse(null);
		if (ev == null) {
			return false;
		}
		Compromisso c = ev.compromisso();
		Long daConversa = c.conversaId();
		if (daConversa == null) {
			return false;
		}
		long conversaId = daConversa;
		Conversa conversa = jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Conversa(rs.getLong("numero_id"), rs.getString("jid"))).optional().orElse(null);
		if (conversa == null) {
			return false;
		}
		String servico = consultas.compromisso(c.id()).servicoNome();
		servico = servico == null ? "horário" : servico;
		String texto = consultas.textoDoCompromisso(c);
		String nome = c.contatoNome();
		boolean pelaIa = ev.origem() == Origem.IA;
		boolean pendente = c.situacao() == Situacao.PENDENTE || c.pendenteAte() != null;
		// Os efeitos que mudam estado (próximo passo, mensagem ao contato, transferência) só valem se o compromisso ainda está onde o evento o deixou: os eventos podem chegar fora de ordem
		// (threads) e o varredor reaplica o adiado depois de a situação ter mudado. O que já não vale só ganha a marca.
		Situacao situacao = c.situacao();
		boolean ativo = situacao != Situacao.CANCELADO;
		boolean completo = true;
		// A oferta da lista de espera (AG6) é um pendente do sistema: não leva o aviso "aguardando", nem o de cancelamento, nem a transferência do vencimento (a pessoa ainda nem aceitou)
		boolean oferta = ListaDeEspera.ehOferta(c);
		switch (ev.tipo()) {
			case "criado" -> {
				if (pelaIa && !oferta) {
					grupo.avisarSe(pendente ? "pendente" : "marcado_ia", eventoId, conversa.numeroId(),
							pendente ? TextosDaAgenda.avisoAguardando(servico, texto, nome) : TextosDaAgenda.avisoMarcado(servico, texto, nome));
					registro.gravarMarcacao(conversaId, conversa.numeroId(), nome, servico, texto, situacaoDoPasso(c), c.inicio(), c.id());
				}
			}
			case "remarcado" -> {
				if (pelaIa && ev.deInicio() != null) {
					grupo.avisarSe("remarcado_ia", eventoId, conversa.numeroId(),
							TextosDaAgenda.avisoRemarcado(servico, consultas.textoDoHorario(ev.deInicio(), profissional(c)), texto, nome));
				}
				if (ativo) {
					registro.atualizar(c.id(), situacaoDoPasso(c), c.inicio(), texto);
				}
			}
			case "cancelado" -> {
				if (pelaIa && !oferta) {
					grupo.avisarSe("cancelado_ia", eventoId, conversa.numeroId(), TextosDaAgenda.avisoCancelado(servico, texto, nome));
				}
				if (!ativo) {
					registro.atualizar(c.id(), "cancelado", null, null);
				}
			}
			case "aprovado" -> {
				if (oferta && (situacao == Situacao.MARCADO || situacao == Situacao.CONFIRMADO)) {
					// DG6.9: a lista de espera reocupou o horário; quem aceitou no chat (origem ia) já foi respondida pela IA, quem foi aprovada pela equipe recebe a confirmação
					registro.gravarMarcacao(conversaId, conversa.numeroId(), nome, servico, texto, "marcado", c.inicio(), c.id());
					registro.atualizar(c.id(), "marcado", null, null);
					grupo.avisarSe("espera", eventoId, conversa.numeroId(), TextosDaEspera.avisoReocupou(servico, texto, nome));
					if (!pelaIa) {
						completo = aoContato(eventoId, conversa, conversaId, EnviosDaAgenda.APROVADO, TextosDaAgenda.confirmado(servico, texto), servico, texto,
								nome, false);
					}
				}
				else if (situacao == Situacao.MARCADO || situacao == Situacao.CONFIRMADO) {
					registro.atualizar(c.id(), "marcado", null, null);
					completo = aoContato(eventoId, conversa, conversaId, EnviosDaAgenda.APROVADO, TextosDaAgenda.confirmado(servico, texto), servico, texto,
							nome,
							false);
				}
			}
			case "expirado" -> {
				if (!ativo && !oferta) {
					registro.atualizar(c.id(), "pre_agendado", null, null);
					if (c.origem() == Origem.IA) {
						grupo.avisarSe("pendente", eventoId, conversa.numeroId(), TextosDaAgenda.avisoVenceu(servico, texto, nome));
						completo = aoContato(eventoId, conversa, conversaId, EnviosDaAgenda.EXPIRADO,
								configs.config(conversa.numeroId()).mensagemAoPassar(), servico, texto, nome, true);
					}
				}
			}
			default -> {
			}
		}
		registro.linhaDoTempo(conversaId, eventoId, c.id(), ev.tipo(), ev.origem().valor(), c.inicio());
		if (completo) {
			envios.reservar(eventoId, conversa.numeroId(), EnviosDaAgenda.EFEITOS_APLICADOS).ifPresent(id -> envios.concluir(id, "enviada", null));
		}
		return completo;
	}

	/** A situação do próximo passo para o compromisso como está agora. */
	private static String situacaoDoPasso(Compromisso c) {
		return switch (c.situacao()) {
			case CANCELADO -> "cancelado";
			case PENDENTE -> "pre_agendado";
			default -> "marcado";
		};
	}

	/** O profissional do compromisso (o recurso do tipo profissional), para o texto do horário. */
	private static @Nullable String profissional(Compromisso c) {
		return c.recursos().stream().filter(r -> r.tipo() == Tipo.PROFISSIONAL).map(RecursoEscolhido::nome).findFirst().orElse(null);
	}

	/**
	 * A mensagem ao contato (aprovado ou vencido), pelos freios: fora da janela de 08:00 às 20:00 ela espera (devolve falso: o evento fica sem a marca para o varredor); no teto do dia
	 * ela não sai e a equipe é avisada. No vencimento a conversa passa para a equipe com o motivo {@code pre_agendamento} antes da mensagem do número.
	 */
	private boolean aoContato(long eventoId, Conversa conversa, long conversaId, String tipo, String texto, String servico, String horario, String nome,
			boolean transferir) {
		// Spec RT: número em teste não escreve sozinho a quem está fora da lista; o evento fica completo, para o varredor não o mandar depois
		if (ignorados.restrito(conversa.numeroId(), conversa.jid())) {
			return true;
		}
		ZoneId fuso = ZoneId.of(consultas.agenda().fuso());
		Instant agora = relogio.instant();
		// DG4.14: no vencimento a conversa passa para a equipe na hora (a equipe precisa saber); só a mensagem do número ao contato espera a janela
		// A transferência só acontece a partir de "ia": repetir (varredor) acha a conversa já passada por este motivo e segue para a mensagem, que a reserva garante uma vez
		boolean transferida = !transferir
				|| locks.comLock(conversa.numeroId(), conversa.jid(), () -> estado.transferir(conversaId, "pre_agendamento", "sistema"))
				|| jdbc.sql(
						"SELECT count(*) FROM atendimento_conversa WHERE conversa_id = ? AND estado = 'humano' AND motivo_transferencia = 'pre_agendamento'")
						.param(conversaId).query(Long.class).single() > 0;
		if (!freios.dentroDaJanela(agora, fuso)) {
			return false;
		}
		if (freios.tetoAtingido(agora, fuso, conversa.numeroId())) {
			grupo.avisar(eventoId, conversa.numeroId(), EnviosDaAgenda.AVISO_DO_LIMITE,
					"⚠️ Limite diário de mensagens da agenda: não avisei " + nome + " (" + servico + " · " + horario + "). Avise pelo celular.");
			return true;
		}
		if (transferida) {
			contato.enviar(eventoId, conversa.numeroId(), conversaId, conversa.jid(), tipo, texto);
		}
		return true;
	}

	/** Os eventos das últimas 24 h sem a marca de efeitos aplicados (a queda entre o commit e o ouvinte, ou uma mensagem adiada pela janela): aplica de novo. Devolve quantos completou. */
	public int varrer() {
		int completos = 0;
		Instant desde = relogio.instant().minus(Duration.ofHours(24));
		// Em páginas, por id: o que espera a janela (ou nunca completa) não segura os eventos novos atrás dele
		long depoisDe = 0;
		while (true) {
			List<Long> pagina = envios.semEfeitosAplicados(desde, depoisDe, PAGINA_DO_VARREDOR);
			for (long eventoId : pagina) {
				if (aplicar(eventoId)) {
					completos++;
				}
				depoisDe = eventoId;
			}
			if (pagina.size() < PAGINA_DO_VARREDOR) {
				return completos;
			}
		}
	}
}
