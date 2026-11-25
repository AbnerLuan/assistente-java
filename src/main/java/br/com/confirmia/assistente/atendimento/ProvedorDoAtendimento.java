package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.custos.RelatorioDeCustos;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.limites.PortaoDosLimites;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/**
 * Quem decide a resposta, para o agendador (provedor.py, o resto, e as constantes de concorrência do endpoint.py): a concorrência, o
 * transporte, o limite de custo e o {@link #chamar}, que nunca lança. O valor inválido de ATENDIMENTO_LLM_CONCORRENCIA derruba a
 * subida; ATENDIMENTO_LLM_MODO é lido só para a faixa (quem o valida é a spec 13).
 */
@Component
@NoPerfilAtendimento
public class ProvedorDoAtendimento {

	private static final Logger log = LoggerFactory.getLogger(ProvedorDoAtendimento.class);
	public static final int CONCORRENCIA_PADRAO = 10;
	public static final int CONCORRENCIA_MIN = 1;
	public static final int CONCORRENCIA_MAX = 50;
	public static final int CONCORRENCIA_PADRAO_GATEWAY = 100;
	public static final int CONCORRENCIA_MAX_GATEWAY = 500;
	private static final Pattern NUMERO = Pattern.compile("[0-9]{1,3}");

	private final EscolhaDoProvedor escolha;
	private final EmpresaDoAtendimento empresa;
	private final IaNaNuvem nuvem;
	private final JdbcClient jdbc;
	private final RelatorioDeCustos custos;
	private final Clock relogio;
	private final PortaoDosLimites portao;
	private final int concorrencia;

	ProvedorDoAtendimento(EscolhaDoProvedor escolha, EmpresaDoAtendimento empresa, IaNaNuvem nuvem, JdbcClient jdbc,
			RelatorioDeCustos custos, Clock relogio, @Value("${assistente.atendimento.concorrencia:${ATENDIMENTO_LLM_CONCORRENCIA:}}") String concorrencia,
			@Value("${assistente.atendimento.modo-llm:${ATENDIMENTO_LLM_MODO:}}") String modo, ConfigDaEmpresa config,
			PortaoDosLimites portao) {
		this.escolha = escolha;
		this.empresa = empresa;
		this.nuvem = nuvem;
		this.jdbc = jdbc;
		this.custos = custos;
		this.relogio = relogio;
		this.portao = portao;
		// A propriedade manda (a 12b e os testes dela); sem ela, a leitura das variáveis do processo, feita na subida pela 13a (D3)
		this.concorrencia = PythonTexto.strip(concorrencia == null ? "" : concorrencia).isEmpty()
				&& PythonTexto.strip(modo == null ? "" : modo).isEmpty() ? config.concorrencia()
						: lerConcorrencia(concorrencia, "gateway".equals(PythonTexto.strip(modo == null ? "" : modo)));
	}

	/** endpoint.ler_concorrencia. A mensagem nunca leva o valor lido. */
	public static int lerConcorrencia(String valor, boolean gateway) {
		int padrao = gateway ? CONCORRENCIA_PADRAO_GATEWAY : CONCORRENCIA_PADRAO;
		int maximo = gateway ? CONCORRENCIA_MAX_GATEWAY : CONCORRENCIA_MAX;
		String limpo = PythonTexto.strip(valor == null ? "" : valor);
		if (limpo.isEmpty()) {
			return padrao;
		}
		if (!NUMERO.matcher(limpo).matches() || Integer.parseInt(limpo) < CONCORRENCIA_MIN || Integer.parseInt(limpo) > maximo) {
			throw new EscolhaDoProvedor.ErroConfiguracao("ATENDIMENTO_LLM_CONCORRENCIA precisa ser um número de " + CONCORRENCIA_MIN
					+ " a " + maximo + (gateway ? " com ATENDIMENTO_LLM_MODO=gateway" : ""));
		}
		return Integer.parseInt(limpo);
	}

	/** Pedidos em aberto ao mesmo tempo, somando as conversas, para os dois provedores. */
	public int concorrencia() {
		return concorrencia;
	}

	/** Gravado em atendimento_pedido.transporte: "gateway" só no transporte novo da empresa. */
	public String transporte() {
		return empresa.transporte();
	}

	/**
	 * Só no nuvem (no empresa não há custo registrado): o cliente chegou ao limite de custo de IA do mês (spec F3, D14; o portão registra o aviso de 80%
	 * e o de 100%) ou a conversa tem limite_diario_usd e o gasto de hoje já chegou nele. O dia e o mês são os do Clock, o mesmo que grava o uso.
	 */
	public boolean limiteAtingido(long conversaId) {
		if (!escolha.nuvemAtiva()) {
			return false;
		}
		if (portao.custoEstourado()) {
			return true;
		}
		Double limite = jdbc.sql("SELECT limite_diario_usd FROM conversa WHERE id = ?").param(conversaId).query(Double.class)
				.optional().orElse(null);
		if (limite == null) {
			return false;
		}
		return custos.gastoDesde(conversaId, Tempo.agora(relogio).substring(0, 10)) >= limite;
	}

	/** O pedido tipado vira o mapa do contrato aqui, na borda dos clientes (endpoint, gateway e nuvem). */
	public Resultado chamar(PedidoAoProvedor pedido, long conversaId, ConfigDoAtendimento.Config config) {
		return chamar(pedido.paraMapa(), conversaId, config);
	}

	/** Pede a decisão ao provedor da instalação. Nunca lança exceção (a não ser o cancelamento). */
	public Resultado chamar(Map<String, Object> pedido, long conversaId, ConfigDoAtendimento.Config config) {
		try {
			if (escolha.nuvemAtiva()) {
				return nuvem.chamar(pedido, conversaId, config);
			}
			return empresa.chamar(pedido, conversaId);
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			log.error("Atendimento: falha inesperada no provedor {}, pedido {} ({})",
					escolha.nuvemAtiva() ? EscolhaDoProvedor.NUVEM : EscolhaDoProvedor.EMPRESA, pedido.get("pedido_id"),
					erro instanceof EmpresaDoAtendimento.NaoConfigurada ? "EmpresaNaoConfigurada" : erro.getClass().getSimpleName());
			return Resultado.comErro("interno");
		}
	}
}
