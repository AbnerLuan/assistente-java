package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA do lote 3: um único evento de passagem do sistema com {@code dados_json} que não é objeto, ou com {@code motivo} lista/objeto, derruba o Início inteiro do cliente com 500
 * ({@code ContagemDeTransferencias.grupoDaTransferencia} lança {@code ErroInternoDoPython}, herdado da paridade com o Python). Prova do defeito (corrigido: o evento malformado cai no grupo sistema).
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.relatorios.ativo=true"})
class DefeitoDadosDoSistemaMalformadosQaTest extends BaseDoPainelDoCliente {

	@BeforeEach
	void cenario() {
		var funcoes = new LinkedHashMap<>(funcoesDoCliente());
		funcoes.put("cliente_config", "editar");
		funcoes.put("cliente_relatorio", "ver");
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", funcoes);
		numeroDoCliente(2, 201, "atend-b1", "conectado");
		this.token = token;
	}

	private String token;

	@Test
	void qa_cax12_3_dados_do_sistema_que_nao_sao_objeto_ou_com_motivo_composto_nao_derrubam_o_inicio() {
		String[] dados = {"{\"motivo\":{\"a\":1}}", "{\"motivo\":[\"x\"]}", "[]", "\"texto\"", "null"};
		var falharam = new java.util.ArrayList<String>();
		for (int i = 0; i < dados.length; i++) {
			long conversa = 640 + i;
			PostgresDeTeste.compartilhado().semearComoDono(2,
					"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + conversa + ", 201, '5542999993" + i
							+ "@s.whatsapp.net', 'C', 'individual', '2026-10-14T20:00:00')",
					"INSERT INTO atendimento_conversa (conversa_id, estado, atualizado_em) VALUES (" + conversa + ", 'humano', now())",
					"INSERT INTO atendimento_evento (conversa_id, tipo, de, para, origem, dados_json, criado_em) VALUES (" + conversa
							+ ", 'estado_alterado', 'ia', 'humano', 'sistema', '" + dados[i] + "'::jsonb, '2026-10-14T21:00:00')");
			if (status(obterFora("/api/cliente/inicio?dias=7", token)) != 200) {
				falharam.add(dados[i]);
			}
			PostgresDeTeste.compartilhado().semearComoDono(2, "DELETE FROM atendimento_evento WHERE conversa_id = " + conversa);
		}
		assertThat(falharam).as("dados_json do sistema que derrubam o Início com 500").isEmpty();
	}
}
