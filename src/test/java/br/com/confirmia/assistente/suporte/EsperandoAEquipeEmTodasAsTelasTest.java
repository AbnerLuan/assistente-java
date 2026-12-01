package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import tools.jackson.databind.JsonNode;

/**
 * Spec U5, lote 4 (U9, CAU5.9.1 a CAU5.9.4): o caso do dono, "3 na lista e 1 no painel". O cliente B tem três conversas sem resposta (a última mensagem é do contato há mais de 15 min) e
 * uma só passada para a equipe e ainda sem resposta dela. Todas as telas de "esperando a equipe" dizem 1; "sem resposta agora" diz 3 e vem em outra coluna. Contato ignorado e bloqueado ficam
 * fora de todas, e a fila de um cliente nunca soma a de outro. Hoje é quinta 15/10/2026 14:30.
 */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class EsperandoAEquipeEmTodasAsTelasTest extends BaseDoSuporte {

	@Autowired
	private FotografiaDosClientes fotografia;
	@Autowired
	private br.com.confirmia.assistente.atendimento.painel.ResumoDosNumeros resumoDosNumeros;

	private String tokenDeB;

	@BeforeEach
	void cenario() {
		var funcoes = new java.util.LinkedHashMap<String, String>();
		for (String funcao : CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")) {
			funcoes.put(funcao, CatalogoDePermissoes.nivelMaximo(funcao));
		}
		tokenDeB = usuarioDoCliente(B, USUARIO_DE_B, "bia.b", funcoes);
		numero(B, 21, "conectado", "2026-10-15T14:00:00");
		// 411: passada para a equipe às 13:50 e sem resposta dela (conta nos dois indicadores)
		conversa(B, 411, 21, "5500000000411", "humano", "2026-10-15T13:50:00", "2026-10-15T13:50:00");
		// 412 e 413: a IA está com elas, mas a última mensagem é do contato e já passou de 15 min (só "sem resposta agora")
		conversa(B, 412, 21, "5500000000412", "ia", null, "2026-10-15T12:00:00");
		conversa(B, 413, 21, "5500000000413", "ia", null, "2026-10-15T11:00:00");
		// 414 ignorada e 415 bloqueada: esperam a equipe, mas não contam em nenhum lugar
		conversa(B, 414, 21, "5500000000414", "humano", "2026-10-15T13:00:00", "2026-10-15T13:00:00");
		conversa(B, 415, 21, "5500000000415", "humano", "2026-10-15T13:10:00", "2026-10-15T13:10:00");
		semear(B,
				"INSERT INTO contato_ignorado (numero_id, contato, apelido, criado_em, criado_por) VALUES (21, '5500000000414', 'Ignorada', now(), 'teste')",
				"INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (21, '5500000000415@s.whatsapp.net', 'pediu', now())");
		// 416: bloqueada pelo número "5511987654321" (com o nono dígito, sem o sufixo) e a conversa vem como "551187654321@s.whatsapp.net": a mesma pessoa, fora das contas
		conversa(B, 416, 21, "551187654321", "humano", "2026-10-15T13:20:00", "2026-10-15T13:20:00");
		semear(B, "INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (21, '5511987654321', 'pediu', now())");
		// A: uma esperando (passada às 13:00): nunca entra nas contas de B
		numero(A, 11, "conectado", "2026-10-15T14:00:00");
		conversa(A, 111, 11, "5500000000111", "humano", "2026-10-15T13:00:00", "2026-10-15T13:00:00");
		ForaDoContexto.chamar(fotografia::voltar);
	}

	private static void conversa(long cliente, long id, long numero, String telefone, String estado, String aguardandoDesde, String ultimaDoContato) {
		semear(cliente,
				"INSERT INTO conversa (id, numero_id, jid, apelido, tipo_jid, criada_em) VALUES (" + id + ", " + numero + ", '" + telefone
						+ "@s.whatsapp.net', 'Contato " + id + "', 'individual', '2026-10-15T10:00:00')",
				"INSERT INTO atendimento_conversa (conversa_id, estado, aguardando_humano_desde, atualizado_em) VALUES (" + id + ", '" + estado + "', "
						+ (aguardandoDesde == null ? "NULL" : "'" + aguardandoDesde + "'") + ", now())",
				"INSERT INTO mensagem (conversa_id, jid, papel, conteudo, criado_em) VALUES (" + id + ", '" + telefone + "@s.whatsapp.net', 'user', 'oi', '"
						+ ultimaDoContato + "')");
	}

	/** CAU5.9.1: a fotografia guarda os dois indicadores em colunas separadas, 1 e 3. */
	@Test
	void cau5_9_1_a_fotografia_guarda_esperando_1_e_sem_resposta_3() {
		assertThat(resumo(B, "esperando_agora")).isEqualTo("1");
		assertThat(resumo(B, "sem_resposta_agora")).isEqualTo("3");
		assertThat(resumo(A, "esperando_agora")).as("a fila de A não entra na de B").isEqualTo("1");
		assertThat(resumo(A, "sem_resposta_agora")).isEqualTo("1");
	}

	/** CAU5.9.2: lista de Clientes e ficha dizem o mesmo número (1) e trazem o "sem resposta agora" (3) à parte. */
	@Test
	void cau5_9_2_lista_e_ficha_da_equipe_dizem_1_esperando_e_3_sem_resposta() {
		JsonNode lista = corpo(obterFora(LISTA, tokenDoDonoDaEquipe()));
		JsonNode b = null;
		for (JsonNode item : lista) {
			if (item.get("id").asLong() == B) {
				b = item;
			}
		}
		assertThat(b).isNotNull();
		assertThat(b.get("esperando_agora").asLong()).isEqualTo(1);
		assertThat(b.get("sem_resposta_agora").asLong()).isEqualTo(3);
		JsonNode ficha = corpo(obterFora(LISTA + "/" + B, tokenDoDonoDaEquipe())).get("resumo");
		assertThat(ficha.get("esperando_agora").asLong()).isEqualTo(1);
		assertThat(ficha.get("sem_resposta_agora").asLong()).isEqualTo(3);
	}

	/** CAU5.9.3: no painel do cliente, o Início, a fila, a lista de conversas e o resumo dos números dizem 1; "sem resposta agora" diz 3, como a Visão geral. */
	@Test
	void cau5_9_3_painel_do_cliente_inicio_fila_e_conversas_dizem_1() {
		var inicio = corpo(obterFora("/api/cliente/inicio", tokenDeB));
		assertThat(inicio.get("esperando_agora").asLong()).isEqualTo(1);
		assertThat(inicio.get("sem_resposta_agora").asLong()).isEqualTo(3);
		assertThat(corpo(obterFora("/api/atendimento/indicadores/sem-resposta", tokenDeB)).get("total").asLong()).isEqualTo(3);
		assertThat(corpo(obterFora("/api/atendimento/aguardando", tokenDeB))).hasSize(1);
		assertThat(corpo(obterFora("/api/atendimento/conversas?estado=aguardando", tokenDeB))).hasSize(1);
	}

	/** CAU5.9.3: o resumo dos números (menu da equipe e do cliente) usa a mesma definição. */
	@Test
	void cau5_9_3_resumo_dos_numeros_diz_1_aguardando() {
		var resumo = ForaDoContexto
				.chamar(() -> br.com.confirmia.assistente.base.cliente.ContextoDoCliente.executar(new br.com.confirmia.assistente.base.cliente.IdDoCliente(B),
						() -> resumoDosNumeros.resumo()));
		var n21 = resumo.stream().filter(m -> ((Number) m.get("numero_id")).longValue() == 21).findFirst().orElseThrow();
		assertThat(((Number) n21.get("aguardando")).longValue()).isEqualTo(1);
	}

	/** CAU5.13.3: abrir a ficha só lê; os dados cadastrais não ganham versão nem telefone. */
	@Test
	void cau5_13_3_o_get_da_ficha_nao_grava_nos_dados_cadastrais() {
		long antes = Long.parseLong(naCamadaTexto("SELECT count(*) FROM equipe.dados_cadastrais"));
		for (int i = 0; i < 2; i++) {
			assertThat(status(obterFora(LISTA + "/" + B, tokenDoDonoDaEquipe()))).isEqualTo(200);
		}
		assertThat(Long.parseLong(naCamadaTexto("SELECT count(*) FROM equipe.dados_cadastrais"))).isEqualTo(antes);
	}

	/** CAU5.9.4: a fila geral da equipe soma 1 de B e 1 de A, sem a ignorada nem a bloqueada, e o total de cada cliente bate com o da lista. */
	@Test
	void cau5_9_4_a_fila_geral_soma_a_mesma_definicao_de_cada_cliente() {
		var fila = corpo(obterFora("/api/equipe/esperando", tokenDoDonoDaEquipe()));
		assertThat(fila.get("total").asLong()).isEqualTo(2);
		Map<Long, Long> porCliente = new java.util.HashMap<>();
		for (JsonNode c : fila.get("clientes")) {
			porCliente.put(c.get("cliente_id").asLong(), c.get("total").asLong());
		}
		assertThat(porCliente).containsEntry(A, 1L).containsEntry(B, 1L);
	}
}
