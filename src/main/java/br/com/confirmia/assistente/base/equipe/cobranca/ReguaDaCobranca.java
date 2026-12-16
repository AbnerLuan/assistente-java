package br.com.confirmia.assistente.base.equipe.cobranca;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CancellationException;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.PercursoDosClientes;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.ConfigDaCobranca.Modo;
import br.com.confirmia.assistente.base.tempo.Monotonico;

/**
 * A régua de inadimplência (spec A, D4, D5 e D6): na subida e a cada {@code assistente.cobranca.regua.intervalo} (1 h) percorre as assinaturas, efetiva os reajustes de preço do dia,
 * recalcula o estado dos fatos e, se mudou, suspende (5º dia de atraso), cancela (15º) ou reativa, com a situação do cliente na mesma transação. Em {@code simulacao} só escreve um
 * {@code INFO} por mudança que <b>faria</b>; em {@code desligada} (o padrão) não roda. A falha de uma assinatura não impede as outras (percurso isolado); duas réguas ao mesmo tempo
 * geram uma transição só (a assinatura é travada). Percorre assinaturas, não clientes: roda na camada da equipe e não pelo {@code PercursoDosClientes} (D12). Com o Asaas ligado,
 * repete o cancelamento e a correção de valor que falharam e, na transição para cancelada, cancela a assinatura no Asaas.
 */
@Component
@NoPerfilAtendimento
public class ReguaDaCobranca implements SmartLifecycle {

	private static final Logger LOG = LoggerFactory.getLogger(ReguaDaCobranca.class);
	private static final String TAREFA = "régua da cobrança";
	static final String AVISO_FIM_DO_TESTE = "aviso_fim_do_teste";

	/** Como terminou uma volta. */
	public record Volta(int tratadas, int mudancas, int falhas) {
	}

	private final Cobranca cobranca;
	private final RepositorioDaCobranca repositorio;
	private final ConfigDaCobranca config;
	private final AvisosDaCobranca avisos;
	private final Monotonico monotonico;
	private final ObjectProvider<DoAsaas> doAsaas;
	private final Duration intervalo;
	private final boolean laco;
	private volatile @Nullable Thread thread;

	ReguaDaCobranca(Cobranca cobranca, RepositorioDaCobranca repositorio, ConfigDaCobranca config, AvisosDaCobranca avisos, Monotonico monotonico,
			ObjectProvider<DoAsaas> doAsaas, @Value("${assistente.cobranca.regua.intervalo:1h}") Duration intervalo,
			@Value("${assistente.cobranca.regua.tarefas-de-fundo:true}") boolean laco) {
		this.cobranca = cobranca;
		this.repositorio = repositorio;
		this.config = config;
		this.avisos = avisos;
		this.monotonico = monotonico;
		this.doAsaas = doAsaas;
		this.intervalo = intervalo;
		this.laco = laco;
	}

	/** Uma volta. Em {@code desligada} não faz nada. */
	public Volta volta() {
		Modo modo = config.modo();
		if (modo == Modo.DESLIGADA) {
			// A régua não muda estado, mas o que já foi decidido (assinatura cancelada, valor combinado) precisa chegar ao Asaas: sem isto ele seguiria cobrando
			int falhasDoAsaas = repetirPendenciasDoAsaas();
			return new Volta(0, 0, falhasDoAsaas);
		}
		if (modo == Modo.SIMULACAO) {
			var previa = cobranca.previa();
			for (var linha : previa) {
				LOG.info("régua (simulação): cliente {} iria de {} para {}", linha.get("cliente_id"), linha.get("de"), linha.get("para"));
			}
			return new Volta(previa.size(), previa.size(), 0);
		}
		List<Long> ids = ContextoDoCliente.naCamadaDaEquipe(repositorio::assinaturasDaRegua);
		int mudancas = 0;
		int falhas = 0;
		for (long id : ids) {
			try {
				if (aplicar(id)) {
					mudancas++;
				}
			}
			catch (CancellationException desligando) {
				throw desligando;
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Tarefa {}: falha na assinatura {}", TAREFA, id, PercursoDosClientes.semMensagem(erro));
			}
		}
		falhas += avisarRenovacoes();
		falhas += repetirPendenciasDoAsaas();
		LOG.info("Tarefa {}: {} assinatura(s) vistas, {} mudança(s), {} falha(s)", TAREFA, ids.size(), mudancas, falhas);
		return new Volta(ids.size(), mudancas, falhas);
	}

	private boolean aplicar(long assinaturaId) {
		var m = cobranca.naTransacao(() -> {
			if (repositorio.travar(assinaturaId).isEmpty()) {
				return null;
			}
			cobranca.efetivarReajuste(assinaturaId);
			return cobranca.recalcular(assinaturaId, "regua", null, null);
		});
		if (m == null) {
			return false;
		}
		cobranca.depois(m, null, "POST", "régua");
		if (!m.mudou()) {
			avisarFimDoTeste(m.clienteId(), assinaturaId);
		}
		return m.mudou();
	}

	/** O aviso à equipe 3 dias antes do fim de um teste sem cobrança nem cortesia (D16): uma vez por assinatura, marcado como evento. */
	private void avisarFimDoTeste(long clienteId, long assinaturaId) {
		var f = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fatos(clienteId));
		// Conta de teste (X20): o teste não corre, então não há fim para avisar
		if (f == null || f.assinatura().id() != assinaturaId || !"teste".equals(f.assinatura().estado()) || f.assinatura().contaDeTeste()) {
			return;
		}
		LocalDate hoje = cobranca.hoje();
		LocalDate fim = f.fimDoTeste(hoje);
		boolean semCobranca = f.pagamentos().stream().allMatch(p -> "cancelado".equals(p.estado()));
		if (fim == null || !semCobranca || f.cortesiaVigente(hoje) || hoje.isBefore(fim.minusDays(config.avisoFimDoTesteDias())) || hoje.isAfter(fim)) {
			return;
		}
		boolean jaAvisou = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.temEvento(assinaturaId, AVISO_FIM_DO_TESTE));
		if (jaAvisou || !avisos.fimDoTeste(assinaturaId, clienteId, fim)) {
			return;
		}
		cobranca.naTransacao(() -> repositorio.registrarEvento(assinaturaId, clienteId, AVISO_FIM_DO_TESTE, "teste", "teste", "regua",
				"aviso à equipe: o teste termina em " + fim,
				null));
	}

	/**
	 * O aviso à equipe 35 dias antes do fim do período do anual parcelado (spec AS, DAS.5): a renovação não é automática. Uma vez por período (o evento leva a data do fim). Devolve quantas
	 * assinaturas deram erro.
	 */
	private int avisarRenovacoes() {
		int falhas = 0;
		for (long id : ContextoDoCliente.naCamadaDaEquipe(repositorio::parceladasLigadas)) {
			try {
				long clienteId = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.clienteDaAssinatura(id).orElse(0L));
				var f = ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.fatos(clienteId));
				if (f == null || f.assinatura().id() != id) {
					continue;
				}
				LocalDate fim = f.fimDoPeriodoParcelado();
				LocalDate hoje = cobranca.hoje();
				if (fim == null || hoje.isBefore(fim.minusDays(Cobranca.DIAS_DO_AVISO_DE_RENOVACAO)) || hoje.isAfter(fim)) {
					continue;
				}
				String acao = "aviso_renovacao_" + fim;
				if (ContextoDoCliente.naCamadaDaEquipe(() -> repositorio.temEvento(id, acao)) || !avisos.renovacao(id, clienteId, fim)) {
					continue;
				}
				cobranca.naTransacao(() -> repositorio.registrarEvento(id, clienteId, acao, f.assinatura().estado(), f.assinatura().estado(), "regua",
						"aviso à equipe: o período do anual termina em " + fim, null));
			}
			catch (CancellationException desligando) {
				throw desligando;
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Tarefa {}: o aviso de renovação da assinatura {} falhou", TAREFA, id, PercursoDosClientes.semMensagem(erro));
			}
		}
		return falhas;
	}

	/** Repete o cancelamento no Asaas que falhou e a correção de valor (D6, D15b). Devolve quantas deram erro. */
	private int repetirPendenciasDoAsaas() {
		DoAsaas asaas = doAsaas.getIfAvailable();
		if (asaas == null) {
			return 0;
		}
		int falhas = 0;
		for (long id : ContextoDoCliente.naCamadaDaEquipe(repositorio::cancelamentosNoAsaasPendentes)) {
			try {
				asaas.cancelarPendente(id);
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Tarefa {}: o cancelamento no Asaas da assinatura {} falhou", TAREFA, id, PercursoDosClientes.semMensagem(erro));
			}
		}
		for (long id : ContextoDoCliente.naCamadaDaEquipe(repositorio::ligadasNoAsaas)) {
			try {
				asaas.conferirValor(id);
			}
			catch (RuntimeException erro) {
				falhas++;
				LOG.error("Tarefa {}: a conferência de valor da assinatura {} falhou", TAREFA, id, PercursoDosClientes.semMensagem(erro));
			}
		}
		return falhas;
	}

	private void rodar() {
		try {
			while (!Thread.currentThread().isInterrupted()) {
				long proximo = monotonico.nanos() + intervalo.toNanos();
				try {
					volta();
				}
				catch (CancellationException desligando) {
					return;
				}
				catch (RuntimeException erro) {
					LOG.error("Tarefa {}: falha na volta; tenta na seguinte", TAREFA, PercursoDosClientes.semMensagem(erro));
				}
				while (monotonico.nanos() < proximo) {
					Thread.sleep(100);
				}
			}
		}
		catch (InterruptedException desligando) {
			Thread.currentThread().interrupt();
		}
	}

	@Override
	public void start() {
		if (laco && (config.modo() != Modo.DESLIGADA || doAsaas.getIfAvailable() != null) && thread == null) {
			var nova = new Thread(this::rodar, "regua-da-cobranca");
			nova.setDaemon(true);
			thread = nova;
			nova.start();
		}
	}

	@Override
	public void stop() {
		Thread atual = thread;
		thread = null;
		if (atual != null) {
			atual.interrupt();
		}
	}

	@Override
	public boolean isRunning() {
		return thread != null;
	}

	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 1000;
	}
}
