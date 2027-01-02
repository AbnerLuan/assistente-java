package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AgendaDoNumero;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.agenda.Situacao;
import br.com.confirmia.assistente.atendimento.ConversaDoModulo;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.atendimento.EstadoDaConversa;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.Envio;

/**
 * O envio dos recados confirmados (spec AGD, DAGD.10 e DAGD.11): um destinatário por vez, com os freios da agenda (janela, teto, espaçamento, pausa), reconferido e reservado sob o lock da conversa e
 * registrado nela antes de soltar. No fim o canal recebe o relatório, uma vez. O {@code enviando} que esta instância não confirmou ficou de uma queda: o que estava saindo vira incerto, o resto não
 * sai mais e o relatório vai uma vez. Nenhum texto, nome ou telefone vai a log.
 */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
public class LacoDosRecados implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDosRecados.class);
	private static final Duration INTERVALO = Duration.ofSeconds(15);
	private static final Duration ESPERA_DO_LOCK = Duration.ofSeconds(30);
	private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	/** A reserva não foi feita (o destinatário deixou de valer sob o lock, ou outro fio chegou antes): nada é enviado. */
	private static final class NaoReservada extends RuntimeException {

		NaoReservada() {
			super("reserva não feita", null, false, false);
		}
	}

	private record Conversa(long numeroId, String jid) {
	}

	private final PercursoDosClientes percurso;
	private final RepositorioDeRecados repositorio;
	private final RecadosDaAgenda recados;
	private final AgendaPeloGrupo canal;
	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final FreiosDaAgenda freios;
	private final EnvioNaConversa envio;
	private final EstadoDaConversa estado;
	private final JdbcClient jdbc;
	private final Clock relogio;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDosRecados(PercursoDosClientes percurso, RepositorioDeRecados repositorio, RecadosDaAgenda recados, AgendaPeloGrupo canal, PortaoDaAgenda portao,
			ConsultasDaAgenda consultas, FreiosDaAgenda freios, EnvioNaConversa envio, EstadoDaConversa estado, JdbcClient jdbc, Clock relogio,
			PropriedadesDasTarefasDoAtendimento tarefas) {
		this.percurso = percurso;
		this.repositorio = repositorio;
		this.recados = recados;
		this.canal = canal;
		this.portao = portao;
		this.consultas = consultas;
		this.freios = freios;
		this.envio = envio;
		this.estado = estado;
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	/** Uma volta em cada cliente ativo; devolve quantas mensagens saíram. */
	public int voltarEmCadaCliente() {
		var total = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: recados", cliente -> total.addAndGet(voltar()));
		return total.get();
	}

	/** Uma volta no cliente do contexto. Uma por vez: o evento da confirmação e o relógio não se atropelam. */
	synchronized int voltar() {
		if (!portao.valeParaCliente()) {
			return 0;
		}
		repositorio.vencer(relogio.instant());
		int enviadas = 0;
		for (var recado : repositorio.enviando()) {
			try {
				if (!recados.emEnvio(recado.id())) {
					repositorio.interromper(recado.id());
					encerrar(recado);
					continue;
				}
				if (enviarProximo(recado)) {
					enviadas++;
				}
				if (repositorio.itens(recado.id()).stream().noneMatch(i -> "pendente".equals(i.estado()) || "enviando".equals(i.estado()))) {
					encerrar(recado);
				}
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException falha) {
				log.error("Agenda: falha no recado {} ({})", recado.id(), falha.getClass().getSimpleName());
			}
		}
		return enviadas;
	}

	private Map<Long, List<RepositorioDeRecados.Item>> porPessoa(long recadoId) {
		var pessoas = new LinkedHashMap<Long, List<RepositorioDeRecados.Item>>();
		repositorio.itens(recadoId).forEach(i -> pessoas.computeIfAbsent(i.conversaId(), k -> new ArrayList<>()).add(i));
		return pessoas;
	}

	private @Nullable Conversa conversa(long conversaId) {
		return jdbc.sql("SELECT numero_id, jid FROM conversa WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Conversa(rs.getLong("numero_id"), rs.getString("jid"))).optional().orElse(null);
	}

	/** Passa pelos que não valem e envia ao primeiro que vale; falso se nada saiu (acabou, ou o número espera a vez). */
	private boolean enviarProximo(RepositorioDeRecados.Recado recado) {
		for (var pessoa : porPessoa(recado.id()).entrySet()) {
			var itens = pessoa.getValue();
			if (itens.stream().noneMatch(i -> "pendente".equals(i.estado()))) {
				continue;
			}
			long conversaId = pessoa.getKey();
			Conversa conversa = conversa(conversaId);
			AgendaDoNumero agenda = conversa == null ? null : portao.valeParaEquipe(conversa.numeroId()).orElse(null);
			if (conversa == null || agenda == null) {
				repositorio.concluirPessoa(recado.id(), conversaId, "pulada", "agenda desligada para o número");
				continue;
			}
			Instant agora = relogio.instant();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			String motivo = conferir(recado, conversa, conversaId, itens, agora, fuso);
			if (motivo == null && freios.tetoAtingido(agora, fuso, conversa.numeroId())) {
				motivo = "limite de mensagens do dia";
			}
			if (motivo != null) {
				repositorio.concluirPessoa(recado.id(), conversaId, "pulada", motivo);
				continue;
			}
			if (freios.pausado(conversa.numeroId(), agora) || freios.esperandoOEspacamento(conversa.numeroId(), agora)) {
				return false;
			}
			Instant vez = freios.reivindicarAVez(conversa.numeroId(), agora);
			if (vez == null) {
				return false;
			}
			switch (enviar(recado, conversa, conversaId, itens, fuso)) {
				case ENVIOU -> {
					return true;
				}
				case ADIAR -> {
					freios.devolverAVez(conversa.numeroId(), vez);
					return false;
				}
				case PULOU -> freios.devolverAVez(conversa.numeroId(), vez);
			}
		}
		return false;
	}

	/** O destinatário ainda vale (DAGD.10)? Nulo se vale; senão o motivo que vai ao relatório. */
	private @Nullable String conferir(RepositorioDeRecados.Recado recado, Conversa conversa, long conversaId, List<RepositorioDeRecados.Item> itens,
			Instant agora, ZoneId fuso) {
		if (!freios.dentroDaJanela(agora, fuso)) {
			return "fora do horário de envio";
		}
		for (var item : itens) {
			Compromisso c;
			try {
				c = consultas.compromisso(item.compromissoId()).compromisso();
			}
			catch (ErroDaAgenda removido) {
				return "o compromisso não existe mais";
			}
			if (!c.inicio().equals(item.inicio())) {
				return "o horário mudou";
			}
			boolean serve = RecadosDaAgenda.CANCELADO.equals(recado.tipo()) ? c.situacao() == Situacao.CANCELADO
					: c.situacao() == Situacao.PENDENTE || c.situacao() == Situacao.MARCADO || c.situacao() == Situacao.CONFIRMADO;
			if (!serve) {
				return "a situação do compromisso mudou";
			}
			if (!Long.valueOf(conversaId).equals(c.conversaId())) {
				return "sem WhatsApp ligado";
			}
		}
		return recados.motivoDeNaoEscrever(conversa.numeroId(), conversaId, conversa.jid());
	}

	private enum Vez {
		ENVIOU, PULOU, ADIAR
	}

	private String textoPara(RepositorioDeRecados.Recado recado, List<RepositorioDeRecados.Item> itens) {
		String texto = java.util.Objects.requireNonNull(recado.texto());
		if (!RecadosDaAgenda.RECADO.equals(recado.tipo()) || !texto.contains("{nome}")) {
			return texto;
		}
		String nome = consultas.compromisso(itens.getFirst().compromissoId()).compromisso().contatoNome();
		return texto.replace("{nome}", TextosDaAgenda.primeiroNome(FerramentasDoGrupo.nomeSeguro(nome)));
	}

	private Vez enviar(RepositorioDeRecados.Recado recado, Conversa conversa, long conversaId, List<RepositorioDeRecados.Item> itens, ZoneId fuso) {
		String texto = textoPara(recado, itens);
		var reservado = new java.util.concurrent.atomic.AtomicBoolean();
		Runnable reservar = () -> {
			String motivo = conferir(recado, conversa, conversaId, itens, relogio.instant(), fuso);
			if (motivo != null) {
				repositorio.concluirPessoa(recado.id(), conversaId, "pulada", motivo);
				throw new NaoReservada();
			}
			if (!repositorio.reservar(recado.id(), conversaId, relogio.instant())) {
				throw new NaoReservada();
			}
			reservado.set(true);
		};
		Envio resultado;
		try {
			resultado = envio.enviarNaConversa(conversaId, texto, waMsgId -> {
				estado.registrarMensagemDaAgenda(
						new ConversaDoModulo(conversaId, conversa.numeroId(), conversa.jid(), "", true, "MODULO", EstadoDaConversa.NOME), texto, waMsgId,
						recado.tipo());
				return 0L;
			}, ESPERA_DO_LOCK, reservar);
		}
		catch (NaoReservada naoReservada) {
			return Vez.PULOU;
		}
		catch (EnvioNaConversa.Recusa recusa) {
			log.info("Agenda: recado {} não enviado à conversa {} ({})", recado.id(), conversaId, recusa.codigo());
			if ("conversa_ocupada".equals(recusa.codigo())) {
				return Vez.ADIAR;
			}
			repositorio.concluirPessoa(recado.id(), conversaId, "falhou",
					"numero_indisponivel".equals(recusa.codigo()) ? "número fora do ar" : "envio recusado");
			return Vez.PULOU;
		}
		catch (CancellationException interrompida) {
			if (reservado.get()) {
				repositorio.concluirPessoa(recado.id(), conversaId, "incerta", null);
			}
			throw interrompida;
		}
		catch (RuntimeException erro) {
			if (!reservado.get()) {
				throw erro;
			}
			log.error("Agenda: falha no recado {} depois da reserva; fica incerto ({})", recado.id(), erro.getClass().getSimpleName());
			repositorio.concluirPessoa(recado.id(), conversaId, "incerta", null);
			freios.depoisDoEnvio(conversa.numeroId(), false, relogio.instant());
			return Vez.ENVIOU;
		}
		String desfecho = resultado.ok() ? "enviada" : resultado.incerto() ? "incerta" : "falhou";
		repositorio.concluirPessoa(recado.id(), conversaId, desfecho, null);
		freios.depoisDoEnvio(conversa.numeroId(), resultado.ok(), relogio.instant());
		return Vez.ENVIOU;
	}

	/** "Avisei 6 de 7" e quem não recebeu, ao canal, uma vez só. */
	private void encerrar(RepositorioDeRecados.Recado recado) {
		var pessoas = porPessoa(recado.id());
		var naoReceberam = new ArrayList<String>();
		int enviadas = 0;
		for (var itens : pessoas.values()) {
			var primeiro = itens.getFirst();
			if ("enviada".equals(primeiro.estado())) {
				enviadas++;
				continue;
			}
			String nome;
			try {
				nome = FerramentasDoGrupo.nomeSeguro(consultas.compromisso(primeiro.compromissoId()).compromisso().contatoNome());
			}
			catch (ErroDaAgenda removido) {
				nome = "contato removido";
			}
			String motivo = switch (primeiro.estado()) {
				case "incerta" -> "não sei se chegou; confira a conversa";
				case "falhou" -> primeiro.motivo() == null ? "a mensagem não saiu" : primeiro.motivo();
				default -> "interrompido".equals(primeiro.motivo()) ? "o envio foi interrompido" : primeiro.motivo();
			};
			naoReceberam.add("- " + nome + ": " + motivo);
		}
		boolean relatar = repositorio.concluir(recado.id(), relogio.instant());
		recados.encerrado(recado.id());
		if (!relatar) {
			return;
		}
		String texto = "Avisei " + enviadas + " de " + pessoas.size() + "."
				+ (naoReceberam.isEmpty() ? "" : "\nNão receberam:\n" + String.join("\n", naoReceberam));
		if (canal.dizer(recado.numeroId(), recado.canalJid(), texto)) {
			repositorio.relatorioEnviado(recado.id());
		}
		else {
			log.error("Agenda: o relatório do recado {} não saiu", recado.id());
		}
	}

	// --- o ciclo de vida ---

	/** A confirmação acorda o laço numa thread à parte (nunca sob o lock de quem confirmou). Parado (os testes), não faz nada. */
	@EventListener
	void aoConfirmar(RecadosDaAgenda.RecadoConfirmado confirmado) {
		if (!rodando) {
			return;
		}
		EXECUTOR.execute(ContextoDoCliente.propagar(() -> {
			try {
				voltar();
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException falha) {
				log.error("Agenda: falha na volta do recado {} ({})", confirmado.recadoId(), falha.getClass().getSimpleName());
			}
		}));
	}

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-dos-recados-da-agenda").start(ContextoDoCliente.propagar(this::rodar));
	}

	private void rodar() {
		while (rodando) {
			try {
				voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Agenda: falha no laço dos recados", PercursoDosClientes.semMensagem(erro));
			}
			try {
				Thread.sleep(INTERVALO);
			}
			catch (InterruptedException interrompido) {
				return;
			}
		}
	}

	@Override
	public synchronized void stop() {
		rodando = false;
		Thread t = laco;
		laco = null;
		if (t != null) {
			t.interrupt();
			try {
				t.join(Duration.ofSeconds(5));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
			}
		}
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
