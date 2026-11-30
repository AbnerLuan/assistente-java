package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * CAU5.5.1 (spec U5 lote 2): {@code conexao} em /api/numeros é conectado, conectando (só com pareamento ativo dentro do prazo) ou
 * desconectado. O {@code status} gravado não muda: depois de um logout a Evolution manda "connecting" e ele fica conectando.
 */
class ConexaoDoNumeroTest extends BaseDeConexao {

	private String conexaoNaLista(long id) {
		return numeroDaLista(id).get("conexao").asString();
	}

	@Test
	void cau5_5_1_status_conectado_e_conexao_conectado() {
		long id = numero("atend-conexao", "open", "conectado", "2026-10-12T10:00:00");
		assertThat(conexaoNaLista(id)).isEqualTo("conectado");
	}

	@Test
	void cau5_5_1_depois_do_logout_o_status_fica_conectando_mas_a_conexao_e_desconectado() {
		long id = numero("atend-conexao", "connecting", "conectando", "2026-10-12T10:00:00");
		assertThat(numeroDaLista(id).get("status").asString()).isEqualTo("conectando");
		assertThat(conexaoNaLista(id)).isEqualTo("desconectado");
	}

	@Test
	void cau5_5_1_conectando_so_com_pareamento_ativo_e_so_dentro_do_prazo() {
		long id = numero("atend-conexao", "connecting", "conectando", "2026-10-12T10:00:00");
		estado.marcarPareamento(id);
		assertThat(conexaoNaLista(id)).isEqualTo("conectando");
		avancar(5 * 60);
		assertThat(conexaoNaLista(id)).as("no limite do prazo ainda vale").isEqualTo("conectando");
		avancar(1);
		assertThat(conexaoNaLista(id)).as("vencido o prazo de 5 min").isEqualTo("desconectado");
		estado.marcarPareamento(id);
		assertThat(conexaoNaLista(id)).isEqualTo("conectando");
		estado.removerPareamento(id);
		assertThat(conexaoNaLista(id)).isEqualTo("desconectado");
	}

	@Test
	void cau5_5_1_conectado_vence_o_pareamento_esquecido() {
		long id = numero("atend-conexao", "open", "conectado", "2026-10-12T10:00:00");
		estado.marcarPareamento(id);
		assertThat(conexaoNaLista(id)).isEqualTo("conectado");
	}
}
