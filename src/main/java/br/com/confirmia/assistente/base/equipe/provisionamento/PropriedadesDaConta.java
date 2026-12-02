package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;

/**
 * A configuração da conta do cliente (spec C, ADR-010): as permissões do primeiro usuário (D13, {@code funcao:nivel}) e os nichos aceitos. Um valor fora do
 * catálogo derruba a subida. Padrão da D13 (revista pela spec P, D5: {@code cliente_config} no lugar de {@code atendimento_config} e {@code atendimento_sombra}): sem {@code conversas} (técnico), envio em massa, integração, assistente técnica e logs. A função
 * {@code atendimento_fila} só tem o nível {@code ver} no catálogo, então é nele que ela entra. {@code cadastroAberto} é a chave geral do cadastro público (D16, padrão desligada) e
 * {@code enderecoPublico} é o endereço do painel dos clientes que os links dos e-mails usam (D18).
 */
@ConfigurationProperties("assistente.conta")
public record PropriedadesDaConta(
		@DefaultValue({
				"numeros:editar", "atendimento_indicadores:ver", "atendimento_conversas:editar", "atendimento_envio:editar", "atendimento_fila:ver",
				"cliente_config:editar", "atendimento_bloqueios:editar", "cliente_equipe:editar",
				"atendimento_exclusao:editar", "cliente_relatorio:editar", "agenda:editar"}) List<String> permissoesDoResponsavel,
		@DefaultValue("estetica") List<String> nichos,
		@DefaultValue("false") boolean cadastroAberto,
		@DefaultValue("https://app.deuretorno.com.br") String enderecoPublico) {

	public PropriedadesDaConta {
		permissoesDoResponsavel = List.copyOf(permissoesDoResponsavel);
		nichos = List.copyOf(nichos);
		enderecoPublico = enderecoPublico.strip().replaceAll("/+$", "");
		grade(permissoesDoResponsavel);
		if (nichos.isEmpty()) {
			throw new IllegalArgumentException("assistente.conta.nichos precisa de ao menos um nicho");
		}
	}

	/** A grade do primeiro usuário: função -> nível, já conferida contra o catálogo de permissões. */
	public Map<String, String> grade() {
		return grade(permissoesDoResponsavel);
	}

	private static Map<String, String> grade(List<String> itens) {
		var grade = new LinkedHashMap<String, String>();
		for (String item : itens) {
			int separador = item.indexOf(':');
			String funcao = separador < 0 ? item : item.substring(0, separador).strip();
			String nivel = separador < 0 ? "" : item.substring(separador + 1).strip();
			var definida = CatalogoDePermissoes.FUNCOES.get(funcao);
			if (definida == null || !definida.niveis().contains(nivel)) {
				throw new IllegalArgumentException("assistente.conta.permissoes-do-responsavel: '" + item + "' não é uma função:nível do catálogo");
			}
			grade.put(funcao, nivel);
		}
		return grade;
	}
}
