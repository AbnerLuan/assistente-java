package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.Agenda;
import br.com.confirmia.assistente.agenda.Compromisso;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.agenda.EnviosDaAgenda;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.PortaoDaAgenda;
import br.com.confirmia.assistente.atendimento.NumerosDoAgendador;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes.Alcance;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O laço da confirmação da véspera e do lembrete do dia (AG5, DG5.1), no molde da retomada: a cada 60 s, em cada cliente ativo com o portão aberto e a agenda ativa, em cada número
 * apontado para ela, <b>no máximo um envio por volta</b>, depois de o espaçamento de 45 a 180 s do número (guardado no banco) passar. Os freios (janela, teto, espaçamento compartilhado
 * com a retomada, pausa por falhas) são do {@link FreiosDaAgenda}; o envio de cada compromisso, do {@link EnvioDoCompromisso}; os avisos à equipe, do {@link AvisosDoDia}. Com o
 * lembrete antes da confirmação (o lembrete tem pressa). O que não coube até o fim da janela fica {@code pulada} (teto ou janela) e entra no aviso da equipe. Só sobe com a chave geral
 * da agenda e as tarefas de fundo do atendimento ligadas (os testes as desligam e chamam {@link #voltarEmCadaCliente}). A thread nunca morre por exceção; o desligamento a interrompe e
 * espera até 5 s.
 */
@Component
@EnableConfigurationProperties(PropriedadesDasTarefasDoAtendimento.class)
@NoPerfilAtendimento
public class LacoDaConfirmacao implements SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(LacoDaConfirmacao.class);
	static final Duration INTERVALO = Duration.ofSeconds(60);
	/** O lembrete só sai até isto depois da hora dele; mais atrasado, fica pulado (DG5.5). */
	static final Duration TOLERANCIA_DO_LEMBRETE = Duration.ofMinutes(30);
	/** Reserva {@code reservada} mais velha que isto: o processo caiu depois da reserva (a subida marca todas; esta é a rede de proteção). */
	static final Duration RESERVA_VENCIDA = Duration.ofMinutes(5);

	static final String ATRASADO = "atrasado";
	static final String JANELA = "janela";
	static final String TETO = "teto";
	static final String NUMERO_PARADO = "numero_parado";
	/** Os motivos de compromisso sem alvo: no fechamento valem no lugar do motivo do número. */
	private static final java.util.Set<String> SEM_ALVO = java.util.Set.of(ConversaParaOEnvio.SEM_TELEFONE, ConversaParaOEnvio.TELEFONE_INVALIDO,
			ConversaParaOEnvio.CONVERSA_INDISPONIVEL, ConversaParaOEnvio.LID);

	private final PercursoDosClientes percurso;
	private final PortaoDaAgenda portao;
	private final ConsultasDaAgenda consultas;
	private final EnviosDaAgenda envios;
	private final FreiosDaAgenda freios;
	private final EnvioDoCompromisso envioDoCompromisso;
	private final AvisosDoDia avisos;
	private final ConversaParaOEnvio conversas;
	private final NumerosDoAgendador numeros;
	private final Clock relogio;
	private final boolean tarefasDeFundo;
	private volatile boolean rodando;
	private volatile @Nullable Thread laco;

	LacoDaConfirmacao(PercursoDosClientes percurso, PortaoDaAgenda portao, ConsultasDaAgenda consultas, EnviosDaAgenda envios, FreiosDaAgenda freios,
			EnvioDoCompromisso envioDoCompromisso, AvisosDoDia avisos, ConversaParaOEnvio conversas, NumerosDoAgendador numeros, Clock relogio,
			PropriedadesDasTarefasDoAtendimento tarefas) {
		this.percurso = percurso;
		this.portao = portao;
		this.consultas = consultas;
		this.envios = envios;
		this.freios = freios;
		this.envioDoCompromisso = envioDoCompromisso;
		this.avisos = avisos;
		this.conversas = conversas;
		this.numeros = numeros;
		this.relogio = relogio;
		this.tarefasDeFundo = tarefas.tarefasDeFundo();
	}

	// --- o que o ciclo de vida e os testes chamam ---

	/** Uma volta em cada cliente ativo com a agenda ligada; devolve quantos envios fez (confirmações e lembretes). */
	public int voltarEmCadaCliente() {
		var enviadas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: confirmação e lembrete", cliente -> enviadas.addAndGet(voltar()));
		return enviadas.get();
	}

	/** Na subida, antes da primeira volta: toda reserva {@code reservada} vira {@code incerta} (ninguém está enviando ainda), em cada cliente ativo: nunca se reenvia. */
	public int recuperarNaSubida() {
		var incertas = new AtomicInteger();
		percurso.paraCada(Alcance.ATIVOS, "agenda: recuperação das confirmações", cliente -> {
			int n = envios.marcarIncertos(null);
			if (n > 0) {
				log.warn("Agenda: {} confirmação(ões) ou lembrete(s) interrompido(s) pela queda ficam como incertos e nunca serão reenviados", n);
			}
			incertas.addAndGet(n);
		});
		return incertas.get();
	}

	// --- uma volta, no cliente do contexto ---

	/** Uma volta no cliente do contexto: cada número da agenda, um de cada vez; a falha de um número não para os outros. */
	int voltar() {
		if (!portao.valeParaCliente()) {
			return 0;
		}
		Agenda agenda;
		try {
			agenda = consultas.agenda();
		}
		catch (ErroDaAgenda semAgenda) {
			return 0;
		}
		if (!agenda.ativa()) {
			return 0;
		}
		Instant agora = relogio.instant();
		envios.marcarIncertos(agora.minus(RESERVA_VENCIDA));
		ZoneId fuso = ZoneId.of(agenda.fuso());
		List<Long> ids = consultas.numerosDaAgenda(agenda.idGravado());
		var ctx = new EnvioDoCompromisso.Contexto(agenda, fuso, ids);
		if (ids.isEmpty()) {
			// Agenda ativa sem número apontado: nada a enviar nem a pular (e o fechamento não acharia dono para os compromissos)
			return 0;
		}
		boolean antesDaAbertura = agora.atZone(fuso).toLocalTime().isBefore(freios.abre());
		try {
			if (freios.passouDaJanela(agora, fuso)) {
				fecharODia(ctx, agora.atZone(fuso).toLocalDate().plusDays(1), agora);
			}
			else if (antesDaAbertura) {
				// Fechamento atrasado: o laço parado entre o fim da janela e a meia-noite (deploy, queda) deixou o dia de hoje sem fechar
				// ... e os pulos valem na hora de fechar da véspera (o aviso deles é do dia anterior, e o fechamento das 20:00 de hoje mantém o dele)
				Instant daVespera = agora.atZone(fuso).toLocalDate().minusDays(1).atTime(freios.fecha()).atZone(fuso).toInstant();
				fecharODia(ctx, agora.atZone(fuso).toLocalDate(), daVespera);
			}
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException erro) {
			// Uma falha no fechamento não impede a volta dos números nem o aviso; nenhum dado de contato vai para o log
			log.error("Agenda: falha ao fechar o dia da confirmação ({})", erro.getClass().getSimpleName());
		}
		int enviadas = 0;
		for (long numeroId : ids) {
			try {
				// O aviso do que não saiu é tentado a cada volta até sair, mas nunca de madrugada: antes da abertura da janela espera; e o que ele lançar não tira a vez do número
				if (!antesDaAbertura && portao.valeParaNumero(numeroId).isPresent()) {
					avisarOsPulados(agenda, numeroId, fuso, agora);
				}
				enviadas += voltaDoNumero(ctx, numeroId, agora);
			}
			catch (CancellationException parando) {
				throw parando;
			}
			catch (RuntimeException erro) {
				// A falha de um número não para os outros; nenhum dado de contato vai para o log
				log.error("Agenda: falha na volta da confirmação do número {} ({})", numeroId, erro.getClass().getSimpleName());
			}
		}
		return enviadas;
	}

	private void avisarOsPulados(Agenda agenda, long numeroId, ZoneId fuso, Instant agora) {
		try {
			avisos.puladosDoDia(agenda, numeroId, fuso, agora);
		}
		catch (CancellationException parando) {
			throw parando;
		}
		catch (RuntimeException erro) {
			log.error("Agenda: falha no aviso dos pulados do número {} ({})", numeroId, erro.getClass().getSimpleName());
		}
	}

	private int voltaDoNumero(EnvioDoCompromisso.Contexto ctx, long numeroId, Instant agora) {
		if (portao.valeParaNumero(numeroId).isEmpty() || numeros.parado(numeroId)) {
			return 0;
		}
		Agenda agenda = ctx.agenda();
		ZoneId fuso = ctx.fuso();
		Predicate<Compromisso> doNumero = c -> conversas.numeroDe(c, ctx.numeros()) == numeroId;
		if (!freios.dentroDaJanela(agora, fuso)) {
			return 0;
		}
		avisos.semConfirmacao(agenda, numeroId, doNumero, fuso, agora);
		if (freios.pausado(numeroId, agora) || freios.esperandoOEspacamento(numeroId, agora)) {
			return 0;
		}
		// A vez do número é reivindicada no banco: dos laços que chegam juntos, um só passa; o teto é lido depois, já com a vez na mão (ninguém mais envia por este número enquanto isso)
		Instant vez = freios.reivindicarAVez(numeroId, agora);
		if (vez == null) {
			return 0;
		}
		var feito = EnvioDoCompromisso.Vez.NENHUMA;
		try {
			if (!freios.tetoAtingido(agora, fuso, numeroId)) {
				feito = lembretes(ctx, numeroId, doNumero, agora);
				if (feito == EnvioDoCompromisso.Vez.NENHUMA) {
					feito = confirmacoes(ctx, numeroId, doNumero, agora);
				}
			}
		}
		finally {
			// Nada saiu (nem por exceção): o número não espera um espaçamento que não houve
			if (feito == EnvioDoCompromisso.Vez.NENHUMA) {
				freios.devolverAVez(numeroId, vez);
			}
		}
		// Só uma tentativa que foi ao POST conta como envio; número fora do ar ou Evolution fora gastam a vez sem enviar
		return feito == EnvioDoCompromisso.Vez.ENVIOU ? 1 : 0;
	}

	/** O lembrete: sai em {@code inicio − lembrete_min_antes}, dentro da janela (antes das 08:00 sai às 08:00 se ainda faltar mais de 30 min); mais de 30 min atrasado, fica pulado (DG5.5). */
	private EnvioDoCompromisso.Vez lembretes(EnvioDoCompromisso.Contexto ctx, long numeroId, Predicate<Compromisso> doNumero, Instant agora) {
		Integer minutos = ctx.agenda().lembreteMinAntes();
		if (minutos == null) {
			return EnvioDoCompromisso.Vez.NENHUMA;
		}
		for (Compromisso c : consultas.paraLembrar(ctx.agenda().idGravado(), agora, agora.plus(Duration.ofMinutes(minutos)))) {
			if (!doNumero.test(c)) {
				continue;
			}
			Instant efetivo = quandoSaiOLembrete(c.inicio(), minutos, ctx.fuso());
			if (efetivo == null) {
				envioDoCompromisso.pular(c, numeroId, EnviosDaAgenda.LEMBRETE, JANELA);
			}
			else if (!efetivo.isAfter(agora) && agora.isAfter(efetivo.plus(TOLERANCIA_DO_LEMBRETE))) {
				envioDoCompromisso.pular(c, numeroId, EnviosDaAgenda.LEMBRETE, ATRASADO);
			}
			else if (!efetivo.isAfter(agora)) {
				var feito = envioDoCompromisso.tentarComVez(c, EnviosDaAgenda.LEMBRETE, numeroId, ctx);
				if (feito != EnvioDoCompromisso.Vez.NENHUMA) {
					return feito;
				}
			}
		}
		return EnvioDoCompromisso.Vez.NENHUMA;
	}

	/** Quando sai o lembrete: a hora dele, ou as 08:00 do dia se cairia antes; nulo se não cabe na janela (depois do fim, ou às 08:00 faltaria menos de 30 min). */
	private @Nullable Instant quandoSaiOLembrete(Instant inicio, int minutos, ZoneId fuso) {
		Instant devido = inicio.minus(Duration.ofMinutes(minutos));
		ZonedDateTime local = devido.atZone(fuso);
		LocalTime abre = freios.abre();
		if (!freios.dentroDaJanela(devido, fuso)) {
			// Antes da abertura sai na abertura do mesmo dia; depois do fechamento, na abertura do dia seguinte (C3), sempre que ainda faltar mais de 30 min
			var dia = local.toLocalDate();
			if (!local.toLocalTime().isBefore(abre)) {
				dia = dia.plusDays(1);
			}
			Instant naAbertura = dia.atTime(abre).atZone(fuso).toInstant();
			return Duration.between(naAbertura, inicio).compareTo(TOLERANCIA_DO_LEMBRETE) > 0 ? naAbertura : null;
		}
		return devido;
	}

	/** A confirmação da véspera: de {@code confirmacao_hora} até o fim da janela, para quem começa amanhã, o de início mais cedo primeiro (DG5.4). */
	private EnvioDoCompromisso.Vez confirmacoes(EnvioDoCompromisso.Contexto ctx, long numeroId, Predicate<Compromisso> doNumero, Instant agora) {
		Agenda agenda = ctx.agenda();
		if (!agenda.confirmacaoAtiva() || agora.atZone(ctx.fuso()).toLocalTime().isBefore(LocalTime.parse(agenda.confirmacaoHora()))) {
			return EnvioDoCompromisso.Vez.NENHUMA;
		}
		LocalDate amanha = agora.atZone(ctx.fuso()).toLocalDate().plusDays(1);
		for (Compromisso c : consultas.paraConfirmar(agenda.idGravado(), amanha)) {
			if (doNumero.test(c)) {
				var feito = envioDoCompromisso.tentarComVez(c, EnviosDaAgenda.CONFIRMACAO, numeroId, ctx);
				if (feito != EnvioDoCompromisso.Vez.NENHUMA) {
					return feito;
				}
			}
		}
		return EnvioDoCompromisso.Vez.NENHUMA;
	}

	/**
	 * Fechou a janela (ou o laço voltou antes da abertura): a confirmação dos compromissos de {@code dia} que não saiu vira {@code pulada}, sempre, por agenda (inclusive os compromissos de
	 * números parados, cuja volta não começa): o motivo real quando o compromisso não tem alvo ({@code telefone_invalido}, {@code sem_telefone}, {@code conversa_indisponivel},
	 * {@code lid}); senão {@code teto} se o teto do número foi atingido, {@code numero_parado} se ele está parado ou desconectado, senão {@code janela}. Portão fechado para o número não pula
	 * (CAG5.4). O aviso à equipe é à parte ({@link AvisosDoDia#puladosDoDia}) e não condiciona o pulo.
	 */
	private void fecharODia(EnvioDoCompromisso.Contexto ctx, LocalDate dia, Instant quando) {
		Agenda agenda = ctx.agenda();
		if (!agenda.confirmacaoAtiva()) {
			return;
		}
		var motivoDoNumero = new java.util.HashMap<Long, String>();
		for (Compromisso c : consultas.paraConfirmar(agenda.idGravado(), dia)) {
			long dono = conversas.numeroDe(c, ctx.numeros());
			if (portao.valeParaNumero(dono).isEmpty()) {
				continue;
			}
			var resolvido = conversas.resolver(c, ctx.numeros());
			String semAlvo = resolvido.alvo() == null ? resolvido.motivo() : null;
			if (semAlvo != null && SEM_ALVO.contains(semAlvo)) {
				envioDoCompromisso.pular(c, dono, EnviosDaAgenda.CONFIRMACAO, semAlvo, quando);
				continue;
			}
			String motivo = motivoDoNumero.computeIfAbsent(dono,
					n -> numeros.parado(n) ? NUMERO_PARADO : freios.tetoAtingido(quando, ctx.fuso(), n) ? TETO : JANELA);
			envioDoCompromisso.pular(c, dono, EnviosDaAgenda.CONFIRMACAO, motivo, quando);
		}
	}

	// --- o ciclo de vida ---

	@Override
	public synchronized void start() {
		if (!tarefasDeFundo || !portao.chaveLigada() || rodando) {
			return;
		}
		rodando = true;
		laco = Thread.ofVirtual().name("laco-da-confirmacao-da-agenda").start(ContextoDoCliente.propagar(this::rodar));
	}

	private void rodar() {
		try {
			recuperarNaSubida();
		}
		catch (CancellationException parando) {
			return;
		}
		catch (RuntimeException erro) {
			log.error("Agenda: falha ao recuperar as confirmações interrompidas", PercursoDosClientes.semMensagem(erro));
		}
		while (rodando) {
			try {
				voltarEmCadaCliente();
			}
			catch (CancellationException parando) {
				return;
			}
			catch (RuntimeException erro) {
				log.error("Agenda: falha no laço da confirmação", PercursoDosClientes.semMensagem(erro));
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
