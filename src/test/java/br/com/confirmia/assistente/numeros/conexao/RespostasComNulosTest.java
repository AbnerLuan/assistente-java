package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** CA25.1: onde a resposta de hoje traz {@code null}, a chave segue presente com valor nulo (records no lugar de Map). */
class RespostasComNulosTest extends BaseDeConexao {

	@Test
	void ca25_1_lista_traz_destino_padrao_e_os_campos_de_situacao_como_null_com_a_chave_presente() {
		long id = semearNumero("b");
		var n = numeroDaLista(id);
		assertThat(n.propertyNames()).containsExactlyInAnyOrderElementsOf(CHAVES_DO_NUMERO);
		for (String chave : new String[]{"destino_padrao", "telefone", "status_em", "motivo", "proxima_tentativa", "aviso"}) {
			assertThat(n.has(chave)).as(chave).isTrue();
			assertThat(n.get(chave).isNull()).as(chave).isTrue();
		}
	}

	@Test
	void ca25_1_cadastro_traz_destino_padrao_null() {
		var r = cadastrar("b", "B");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).has("destino_padrao")).isTrue();
		assertThat(corpo(r).get("destino_padrao").isNull()).isTrue();
		assertThat(texto(r)).contains("\"destino_padrao\":null");
	}

	@Test
	void ca25_1_atualizar_traz_destino_padrao_null() {
		long id = semearNumero("b");
		var r = patch(id, corpoJson("apelido", "Novo"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).has("destino_padrao")).isTrue();
		assertThat(corpo(r).get("destino_padrao").isNull()).isTrue();
	}

	@Test
	void ca25_1_qr_e_reconectar_conectados_trazem_qr_null_com_a_chave() {
		long id = semearNumero("b", "conectando", "2026-10-12T09:00:00");
		evo.instancia("b", "open", JID_A);
		var r = qr(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"status\":\"conectado\",\"qr\":null}");
		var rc = reconectar(id);
		assertThat(status(rc)).as(texto(rc)).isEqualTo(200);
		assertThat(corpo(rc).has("qr")).isTrue();
		assertThat(corpo(rc).get("qr").isNull()).isTrue();
		assertThat(corpo(rc).get("status").asString()).isEqualTo("conectado");
	}

	@Test
	void ca25_1_conectar_novo_ja_conectado_traz_qr_null_e_destino_padrao_null_no_numero() {
		evo.aoCriar(nome -> evo.instancias().get(nome).estado = "open");
		var r = conectarNovo("joao-vendas", "João");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).propertyNames()).containsExactlyInAnyOrder("numero", "qr");
		assertThat(corpo(r).get("qr").isNull()).isTrue();
		assertThat(corpo(r).get("numero").has("destino_padrao")).isTrue();
		assertThat(corpo(r).get("numero").get("destino_padrao").isNull()).isTrue();
	}

	@Test
	void ca25_1_status_sem_dono_traz_telefone_null_com_a_chave() {
		long id = semearNumero("b", "desconhecido", null);
		evo.instancia("b", "connecting", null);
		var r = consultarStatus(id);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactlyInAnyOrder("status", "telefone", "status_em");
		assertThat(corpo(r).get("telefone").isNull()).isTrue();
	}
}
