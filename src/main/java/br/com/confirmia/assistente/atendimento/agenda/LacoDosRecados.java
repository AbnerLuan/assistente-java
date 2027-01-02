package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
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
import br.com.confirmia.assistente.atendimento.RecadoNoCanal;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.canal.Envio;

/**
 * O envio dos recados confirmados (spec AGD, DAGD.10 e DAGD.11): um destinatário por vez, com os freios da agenda (janela, teto, espaçamento, pausa), reconferido e reservado sob o lock da conversa e
 * registrado nela antes de soltar. No fim o canal recebe o relatório, uma vez. O {@code enviando} que esta instância não confirmou ficou de uma queda, e o que passou do prazo não sai mais: o que
 * estava saindo vira incerto, o resto é pulado e o relatório é tentado. Nenhum texto, nome ou telefone vai a log.
 */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
public class LacoDosRecados implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDosRecados.class);
	private static final Duration INTERVALO = Duration.ofSeconds(5);
	/** Conversa ocupada fica para a volta seguinte: uma espera longa seguraria as outras. */
	private static final Duration ESPERA_DO_LOCK = Duration.ofSeconds(5);
	private static final Duration ENTRE_TENTATIVAS = Duration.ofSeconds(60);
	private static final String FORA_DO_PRAZO = "passou do prazo de envio";
	private static final List<String> SAIU = List.of("enviada", "enviando", "incerta");
	private static final ExecutorService EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

	/** A reserva não foi feita (o destinatário deixou de valer sob o lock, ou outro fio chegou antes): nada é enviado. */
	private static final class NaoReservada extends RuntimeException {

		NaoReservada() {
			super("reserva não feita", null, false, false);
		}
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
	private final Clock relogio;
	private final boolean tarefasDeFundo;
	private final Map<Long, ReentrantLock> voltas = new ConcurrentHashMap<>();
	/** Quando o relatório de cada recado foi tentado, para não insistir a cada volta. */
	private final Map<Long, Instant> tentativas = new ConcurrentHashMap<>();
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDosRecados(PercursoDosClientes percurso, RepositorioDeRecados repositorio, RecadosDaAgenda recados, AgendaPeloGrupo canal, PortaoDaAgenda portao,
			ConsultasDaAgenda consultas, FreiosDaAgenda freios, EnvioNaConversa envio, EstadoDaConversa estado, Clock relogio,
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
		this.relogio = relogio;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	/** Uma volta em cada cliente ativo; devolve quantas mensagens saíram. */
	public int voltarEmCadaCliente() {
		var total = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: recados", cliente -> total.addAndGet(voltar()));
		return total.get();
	}

	/**
	 * Uma volta no cliente do contexto. Uma por vez em cada cliente: a do evento e a do relógio não se atropelam, e um cliente lento não segura a dos outros. O prazo e o relatório pendente valem mesmo com
	 * a função desligada.
	 */
	int voltar() {
		var trava = voltas.computeIfAbsent(ContextoDoCliente.exigir().valor(), k -> new ReentrantLock());
		if (!trava.tryLock()) {
			return 0;
		}
		try {
			return umaVolta();
		}
		finally {
			trava.unlock();
		}
	}

	private static boolean passouDoPrazo(RepositorioDeRecados.Recado recado, Instant agora) {
		var confirmado = recado.confirmadoEm();
		return confirmado == null || !agora.isBefore(confirmado.plus(RecadoNoCanal.PRAZO_DO_ENVIO));
	}

	private int umaVolta() {
		for (var recado : repositorio.relatoriosPendentes(relogio.instant().minus(RecadoNoCanal.PRAZO_DO_ENVIO))) {
			Instant tentada = tentativas.get(recado.id());
			if ((tentada == null || !relogio.instant().isBefore(tentada.plus(ENTRE_TENTATIVAS))) && repositorio.reivindicarRelatorio(recado.id())) {
				relatar(recado);
			}
		}
		boolean ligada = portao.valeParaCliente();
		repositorio.vencer(relogio.instant());
		int enviadas = 0;
		for (var recado : repositorio.enviando()) {
			try {
				if (passouDoPrazo(recado, relogio.instant())) {
					repositorio.interromper(recado.id(), FORA_DO_PRAZO);
					encerrar(recado);
					continue;
				}
				if (!recados.emEnvio(recado.id())) {
					repositorio.interromper(recado.id(), "interrompido");
					encerrar(recado);
					continue;
				}
				if (!ligada) {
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

	private static List<Long> ids(List<RepositorioDeRecados.Item> itens) {
		return itens.stream().map(RepositorioDeRecados.Item::id).toList();
	}

	/** Por onde a pessoa recebe: a conversa dela no número que recebeu o pedido; senão, a do compromisso mais próximo. */
	private long conversaDaPessoa(RepositorioDeRecados.Recado recado, List<RepositorioDeRecados.Item> itens) {
		for (var item : itens) {
			var c = recados.conversa(item.conversaId());
			if (c != null && c.numeroId() == recado.numeroId()) {
				return item.conversaId();
			}
		}
		return itens.getFirst().conversaId();
	}

	/** Passa pelos que não valem e envia ao primeiro que vale; falso se nada saiu (acabou, ou o número espera a vez). */
	private boolean enviarProximo(RepositorioDeRecados.Recado recado) {
		for (var itens : recados.porPessoa(repositorio.itens(recado.id())).values()) {
			if (itens.stream().noneMatch(i -> "pendente".equals(i.estado()))) {
				continue;
			}
			// A pessoa que já tem envio (feito, saindo ou incerto) não recebe de novo: o que sobrou dela só é fechado
			if (itens.stream().anyMatch(i -> SAIU.contains(i.estado()))) {
				repositorio.concluirPessoa(itens.stream().filter(i -> "pendente".equals(i.estado())).map(RepositorioDeRecados.Item::id).toList(), "pulada",
						"já recebeu este recado");
				continue;
			}
			long conversaId = conversaDaPessoa(recado, itens);
			var conversa = recados.conversa(conversaId);
			AgendaDoNumero agenda = conversa == null ? null : portao.valeParaEquipe(conversa.numeroId()).orElse(null);
			if (conversa == null || agenda == null) {
				repositorio.concluirPessoa(ids(itens), "pulada", conversa == null ? "sem WhatsApp ligado" : "agenda desligada para o número");
				continue;
			}
			Instant agora = relogio.instant();
			ZoneId fuso = ZoneId.of(agenda.fuso());
			String motivo = conferir(recado, itens, agora, fuso);
			if (motivo == null && freios.tetoAtingido(agora, fuso, conversa.numeroId())) {
				motivo = "limite de mensagens do dia";
			}
			if (motivo != null) {
				repositorio.concluirPessoa(ids(itens), "pulada", motivo);
				continue;
			}
			if (freios.pausado(conversa.numeroId(), agora) || freios.esperandoParaORecado(conversa.numeroId(), agora)) {
				return false;
			}
			switch (enviar(recado, conversa, conversaId, itens, fuso)) {
				case ENVIOU -> {
					return true;
				}
				case ADIAR -> {
					return false;
				}
				case PULOU -> {
				}
			}
		}
		return false;
	}

	/** A pessoa ainda pode receber (DAGD.10)? Nulo se pode; senão o motivo que vai ao relatório. */
	private @Nullable String conferir(RepositorioDeRecados.Recado recado, List<RepositorioDeRecados.Item> itens, Instant agora, ZoneId fuso) {
		if (passouDoPrazo(recado, agora)) {
			return FORA_DO_PRAZO;
		}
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
			if (!c.inicio().isAfter(agora)) {
				return "o horário já começou";
			}
			boolean serve = RecadosDaAgenda.CANCELADO.equals(recado.tipo()) ? c.situacao() == Situacao.CANCELADO
					: c.situacao() == Situacao.PENDENTE || c.situacao() == Situacao.MARCADO || c.situacao() == Situacao.CONFIRMADO;
			if (!serve) {
				return "a situação do compromisso mudou";
			}
			if (!Long.valueOf(item.conversaId()).equals(c.conversaId())) {
				return "sem WhatsApp ligado";
			}
			var conversa = recados.conversa(item.conversaId());
			if (conversa == null) {
				return "sem WhatsApp ligado";
			}
			// Vale para todas as conversas da pessoa: bloqueada ou ignorada numa, não recebe pela outra
			String recusa = recados.motivoDeNaoEscrever(conversa.numeroId(), item.conversaId(), conversa.jid());
			if (recusa != null) {
				return recusa;
			}
		}
		return null;
	}

	private enum Vez {
		ENVIOU, PULOU, ADIAR
	}

	private String textoPara(RepositorioDeRecados.Recado recado, List<RepositorioDeRecados.Item> itens) {
		String texto = java.util.Objects.requireNonNull(recado.texto());
		if (!RecadosDaAgenda.RECADO.equals(recado.tipo()) || !texto.contains("{nome}")) {
			return texto;
		}
		return RecadosDaAgenda.comNome(texto, consultas.compromisso(itens.getFirst().compromissoId()).compromisso().contatoNome());
	}

	private Vez enviar(RepositorioDeRecados.Recado recado, RecadosDaAgenda.Conversa conversa, long conversaId, List<RepositorioDeRecados.Item> itens,
			ZoneId fuso) {
		String texto = textoPara(recado, itens);
		List<Long> ids = ids(itens);
		var reservado = new java.util.concurrent.atomic.AtomicBoolean();
		Runnable reservar = () -> {
			String motivo = conferir(recado, itens, relogio.instant(), fuso);
			if (motivo != null) {
				repositorio.concluirPessoa(ids, "pulada", motivo);
				throw new NaoReservada();
			}
			if (!repositorio.reservar(ids, conversaId, relogio.instant())) {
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
			repositorio.concluirPessoa(ids, "falhou", "numero_indisponivel".equals(recusa.codigo()) ? "número fora do ar" : "envio recusado");
			return Vez.PULOU;
		}
		catch (CancellationException interrompida) {
			if (reservado.get()) {
				repositorio.concluirPessoa(ids, "incerta", null);
			}
			throw interrompida;
		}
		catch (RuntimeException erro) {
			if (!reservado.get()) {
				throw erro;
			}
			log.error("Agenda: falha no recado {} depois da reserva; fica incerto ({})", recado.id(), erro.getClass().getSimpleName());
			repositorio.concluirPessoa(ids, "incerta", null);
			freios.depoisDoRecado(conversa.numeroId(), false, relogio.instant());
			return Vez.ENVIOU;
		}
		String desfecho = resultado.ok() ? "enviada" : resultado.incerto() ? "incerta" : "falhou";
		repositorio.concluirPessoa(ids, desfecho, null);
		freios.depoisDoRecado(conversa.numeroId(), resultado.ok(), relogio.instant());
		return Vez.ENVIOU;
	}

	/** Conclui o envio (o texto sai do banco) e manda o relatório, uma vez. */
	private void encerrar(RepositorioDeRecados.Recado recado) {
		boolean deve = repositorio.concluir(recado.id(), relogio.instant());
		recados.encerrado(recado.id());
		if (deve) {
			relatar(recado);
		}
	}

	/** "Avisei 6 de 7" e quem não recebeu. Só se tenta de novo o relatório que se sabe que não saiu, e só dentro do prazo. */
	private void relatar(RepositorioDeRecados.Recado recado) {
		// Uma falha aqui não deixa o relatório preso em "enviando": antes do envio, é certo que não saiu; durante ele, não se sabe
		var tentou = new java.util.concurrent.atomic.AtomicBoolean();
		try {
			mandarRelatorio(recado, tentou);
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException falha) {
			log.error("Agenda: falha no relatório do recado {} ({})", recado.id(), falha.getClass().getSimpleName());
			tentativas.put(recado.id(), relogio.instant());
			repositorio.relatorio(recado.id(), tentou.get() ? null : "pendente");
		}
	}

	private void mandarRelatorio(RepositorioDeRecados.Recado recado, java.util.concurrent.atomic.AtomicBoolean tentou) {
		var pessoas = recados.porPessoa(repositorio.itens(recado.id()));
		var naoReceberam = new ArrayList<String>();
		int enviadas = 0;
		for (var itens : pessoas.values()) {
			// O item que saiu diz o que houve com a pessoa, mesmo que outro dela tenha ficado para trás
			var primeiro = itens.stream().filter(i -> SAIU.contains(i.estado())).findFirst().orElse(itens.getFirst());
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
		String texto = "Avisei " + enviadas + " de " + pessoas.size() + "."
				+ (naoReceberam.isEmpty() ? "" : "\nNão receberam:\n" + String.join("\n", naoReceberam));
		tentativas.put(recado.id(), relogio.instant());
		tentou.set(true);
		Envio saida = canal.dizer(recado.numeroId(), recado.canalJid(), texto);
		if (saida != null && saida.ok()) {
			repositorio.relatorio(recado.id(), "enviada");
			tentativas.remove(recado.id());
		}
		else if (saida == null || !saida.incerto()) {
			repositorio.relatorio(recado.id(), "pendente");
		}
		else {
			repositorio.relatorio(recado.id(), null);
			log.error("Agenda: o relatório do recado {} ficou sem desfecho", recado.id());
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
