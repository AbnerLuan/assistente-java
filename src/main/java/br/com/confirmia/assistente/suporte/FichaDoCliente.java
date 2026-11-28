package br.com.confirmia.assistente.suporte;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.suporte.AtendimentosDeSuporte;
import br.com.confirmia.assistente.base.equipe.suporte.FichasDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumoDoCliente;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes;
import br.com.confirmia.assistente.base.equipe.suporte.ResumosDosClientes.ClienteNaLista;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A ficha do cliente (spec Suporte, S2, D5): conta, assinatura com as cobranças, a fotografia (números, limites e avisos), os acessos da equipe e o suporte (os minutos do mês e os
 * últimos atendimentos). Tudo vem da camada da equipe: a ficha nunca entra no contexto do cliente, então abri-la não é acesso a ele e não vai à auditoria dele. As ações de cobrança
 * não moram aqui: são as rotas da assinatura (D5).
 */
@Component
@NoPerfilAtendimento
@ConditionalOnProperty(name = "assistente.suporte.ativo", havingValue = "true")
public class FichaDoCliente {

	static final int ULTIMOS = 20;
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final ResumosDosClientes resumos;
	private final FichasDosClientes fichas;
	private final AtendimentosDeSuporte atendimentos;
	private final ListaDeClientes lista;

	FichaDoCliente(ResumosDosClientes resumos, FichasDosClientes fichas, AtendimentosDeSuporte atendimentos, ListaDeClientes lista) {
		this.resumos = resumos;
		this.fichas = fichas;
		this.atendimentos = atendimentos;
		this.lista = lista;
	}

	/** A ficha do cliente; vazio se o cliente não existe. */
	public Optional<Map<String, Object>> montar(long clienteId) {
		Optional<ClienteNaLista> achado = resumos.doCliente(clienteId);
		if (achado.isEmpty()) {
			return Optional.empty();
		}
		ClienteNaLista cliente = achado.get();
		ResumoDoCliente resumo = cliente.resumo();
		Map<String, Object> conta = fichas.conta(clienteId);
		var ficha = new LinkedHashMap<String, Object>();
		var dados = new LinkedHashMap<String, Object>();
		dados.put("id", cliente.id());
		dados.put("nome", cliente.nome());
		dados.put("situacao", cliente.situacao());
		dados.put("criado_em", conta == null ? null : conta.get("criado_em"));
		ficha.put("cliente", dados);
		ficha.put("conta", conta);
		ficha.put("assinatura", fichas.assinatura(clienteId));
		ficha.put("resumo", resumo == null ? null : lista.medidas(resumo, lista.atencao(resumo)));
		ficha.put("avisos", avisos(resumo));
		ficha.put("acessos", fichas.acessos(clienteId, ULTIMOS));
		var suporte = new LinkedHashMap<String, Object>();
		suporte.put("minutos_mes", atendimentos.minutosDoMes(clienteId));
		suporte.put("ultimos", atendimentos.ultimos(clienteId, ULTIMOS).stream().map(FichaDoCliente::atendimento).toList());
		ficha.put("suporte", suporte);
		return Optional.of(ficha);
	}

	private static Map<String, Object> atendimento(AtendimentosDeSuporte.Atendimento a) {
		var m = new LinkedHashMap<String, Object>();
		m.put("id", a.id());
		m.put("em", a.em());
		m.put("canal", a.canal());
		m.put("minutos", a.minutos());
		m.put("resumo", a.resumo());
		m.put("membro", a.membro());
		return m;
	}

	/** Os avisos de limite do mês por tipo ({@code {tipo: {total, ultimo_em}}}), como a fotografia os guardou; vazio sem fotografia. */
	private static @Nullable Object avisos(@Nullable ResumoDoCliente resumo) {
		if (resumo == null || resumo.avisosMes() == null) {
			return Map.of();
		}
		JsonNode no = JSON.readTree(resumo.avisosMes());
		return no;
	}
}
