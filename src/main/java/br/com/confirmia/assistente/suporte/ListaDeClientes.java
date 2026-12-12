package br.com.confirmia.assistente.suporte;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.cobranca.ContasDeTeste;
import br.com.confirmia.assistente.base.equipe.cadastral.RegrasDosDados;
import br.com.confirmia.assistente.base.equipe.cadastral.DadosCadastrais;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes.ClienteNaLista;

/**
 * A lista de clientes da equipe (spec Suporte, S1, D2 e D3): a fotografia de cada cliente na ordem de atenção (primeiro quem tem número desconectado há mais de 30 minutos,
 * falha, custo de IA a partir de 80% ou fotografia com erro; depois por nome). Só lê a camada da equipe: nenhum banco de cliente é aberto por pedido, então listar não é
 * acesso ao cliente e não vai à auditoria dele.
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class ListaDeClientes {

	static final Duration DESCONECTADO_HA_MAIS_DE = Duration.ofMinutes(30);
	static final int LIMIAR_DO_CUSTO = 80;

	private final ResumosDosClientes resumos;
	private final DadosCadastrais dadosCadastrais;
	private final Clock relogio;
	private final ContasDeTeste contasDeTeste;

	ListaDeClientes(ResumosDosClientes resumos, DadosCadastrais dadosCadastrais, Clock relogio, ContasDeTeste contasDeTeste) {
		this.contasDeTeste = contasDeTeste;
		this.resumos = resumos;
		this.dadosCadastrais = dadosCadastrais;
		this.relogio = relogio;
	}

	private record Item(String nome, long id, boolean atencao, Map<String, Object> corpo) {
	}

	public List<Map<String, Object>> listar(@Nullable String situacao) {
		var itens = new ArrayList<Item>();
		// Uma leitura só para a lista inteira (a tela não faz um pedido por cliente): o que falta na ficha cadastral vigente de cada um
		Map<Long, List<String>> faltando = dadosCadastrais.faltandoDosClientes();
		var deTeste = contasDeTeste.ids();
		for (ClienteNaLista cliente : resumos.listar(situacao)) {
			ResumoDoCliente resumo = cliente.resumo();
			List<String> atencao = atencao(resumo);
			var corpo = corpo(cliente, resumo, atencao, deTeste.contains(cliente.id()));
			List<String> falta = faltando.getOrDefault(cliente.id(), RegrasDosDados.faltando(Map.of()));
			corpo.put("dados_completos", falta.isEmpty());
			corpo.put("dados_faltando", falta);
			itens.add(new Item(cliente.nome(), cliente.id(), !atencao.isEmpty(), corpo));
		}
		itens.sort(Comparator.comparing(Item::atencao).reversed().thenComparing(Item::nome, String.CASE_INSENSITIVE_ORDER).thenComparingLong(Item::id));
		return itens.stream().map(Item::corpo).toList();
	}

	/** Os selos de atenção do cliente (a tela mostra um por sinal). */
	public List<String> atencao(@Nullable ResumoDoCliente resumo) {
		var selos = new ArrayList<String>();
		if (resumo == null) {
			return selos;
		}
		if ("desconectado".equals(resumo.numeroPiorStatus()) && desconectadoHaMuito(resumo.numeroPiorStatusEm())) {
			selos.add("numero_desconectado");
		}
		if (resumo.falhas24h() != null && resumo.falhas24h() > 0) {
			selos.add("falhas");
		}
		Integer percentual = resumo.custoIaPercentual();
		if (percentual != null && percentual >= 100) {
			selos.add("custo_100");
		}
		else if (percentual != null && percentual >= LIMIAR_DO_CUSTO) {
			selos.add("custo_80");
		}
		if (resumo.erroEm() != null) {
			selos.add("fotografia_falhou");
		}
		return selos;
	}

	private boolean desconectadoHaMuito(@Nullable String desde) {
		if (desde == null) {
			return true;
		}
		try {
			return !LocalDateTime.parse(desde).isAfter(LocalDateTime.now(relogio).minus(DESCONECTADO_HA_MAIS_DE));
		}
		catch (DateTimeParseException ilegivel) {
			return true;
		}
	}

	private Map<String, Object> corpo(ClienteNaLista cliente, @Nullable ResumoDoCliente resumo, List<String> atencao, boolean deTeste) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("id", cliente.id());
		corpo.put("nome", cliente.nome());
		corpo.put("situacao", cliente.situacao());
		corpo.put("conta_de_teste", deTeste);
		corpo.putAll(medidas(resumo, atencao, deTeste));
		return corpo;
	}

	/** Os campos da fotografia (todos nulos se ela ainda não rodou; sem dia de teste na conta de teste) mais o dia do teste, o "atualizado há" e os selos de atenção: a lista e a ficha mostram os mesmos. */
	Map<String, Object> medidas(@Nullable ResumoDoCliente resumo, List<String> atencao, boolean deTeste) {
		var corpo = new LinkedHashMap<String, Object>();
		corpo.put("assinatura", resumo == null ? null : resumo.assinatura());
		corpo.put("numeros_total", resumo == null ? null : resumo.numerosTotal());
		corpo.put("numeros_conectados", resumo == null ? null : resumo.numerosConectados());
		corpo.put("numero_pior_status", resumo == null ? null : resumo.numeroPiorStatus());
		corpo.put("numero_pior_status_em", resumo == null ? null : resumo.numeroPiorStatusEm());
		corpo.put("ultima_recebida_em", resumo == null ? null : resumo.ultimaRecebidaEm());
		corpo.put("falhas_24h", resumo == null ? null : resumo.falhas24h());
		corpo.put("esperando_agora", resumo == null ? null : resumo.esperandoAgora());
		corpo.put("sem_resposta_agora", resumo == null ? null : resumo.semRespostaAgora());
		corpo.put("custo_ia_mes_usd", resumo == null ? null : resumo.custoIaMesUsd());
		corpo.put("limite_custo_ia_usd", resumo == null ? null : resumo.limiteCustoIaUsd());
		corpo.put("custo_ia_percentual", resumo == null ? null : resumo.custoIaPercentual());
		// Spec X, lote 6 (X20): a conta de teste não conta dias de teste (o teste não corre); o resto da fotografia, selos de atenção inclusive, segue
		corpo.put("inicio_do_teste", resumo == null || deTeste ? null : resumo.inicioDoTeste());
		corpo.put("dia_do_teste", resumo == null || deTeste ? null : DiaDoTeste.de(resumo.inicioDoTeste(), relogio));
		corpo.put("minutos_de_suporte_mes", resumo == null ? null : resumo.minutosDeSuporteMes());
		// A linha que só tem o erro (a primeira fotografia falhou) nunca foi calculada: sem "calculado em" nem "atualizado há"
		ResumoDoCliente calculada = resumo != null && resumo.numerosTotal() != null ? resumo : null;
		corpo.put("calculado_em", calculada == null ? null : calculada.calculadoEm());
		corpo.put("atualizado_ha_s", calculada == null ? null : Math.max(0, relogio.instant().getEpochSecond() - calculada.calculadoEmSegundos()));
		corpo.put("erro_em", resumo == null ? null : resumo.erroEm());
		corpo.put("atencao", atencao);
		return corpo;
	}
}
