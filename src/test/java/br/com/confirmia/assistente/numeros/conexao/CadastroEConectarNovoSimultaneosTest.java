package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.RepeatedTest;
import org.springframework.test.web.servlet.MvcResult;

/**
 * CA25.6: cadastro e conectar-novo da mesma instância ao mesmo tempo dividem a trava de criação: um vence e o outro recebe o 409 de
 * antes (o do conectar-novo, ou "Conexão sendo criada pelo painel" / "Conexão já cadastrada" no cadastro).
 */
class CadastroEConectarNovoSimultaneosTest extends BaseDeConexao {

	private static final String SENDO_CRIADA = "Conexão sendo criada pelo painel";
	private static final String JA_CADASTRADA = "Conexão já cadastrada";

	@RepeatedTest(5)
	void ca25_6_cadastrar_e_conectar_novo_simultaneos_da_mesma_instancia_dao_um_vencedor_e_o_409_de_antes() throws Exception {
		evo.atrasar("create", 200);
		var r = emParalelo(List.<Supplier<MvcResult>>of(() -> cadastrar("corrida-mista", "A"), () -> conectarNovo("corrida-mista", "B")));
		var codigos = r.stream().map(x -> status(x)).toList();
		assertThat(codigos.stream().filter(c -> c == 409)).as(codigos.toString()).hasSize(1);
		assertThat(codigos.stream().filter(c -> c == 201)).as(codigos.toString()).hasSize(1);

		var cadastro = r.get(0);
		var conectar = r.get(1);
		if (status(cadastro) == 409) {
			// conectar-novo venceu: um create só, uma linha
			assertThat(corpo(cadastro).get("detail").asString()).isIn(SENDO_CRIADA, JA_CADASTRADA);
			assertThat(evo.chamadas("create")).hasSize(1);
		}
		else {
			// cadastro venceu: o conectar-novo recusa sem criar nada na Evolution
			assertThat(corpo(conectar).get("detail").asString()).isEqualTo(ConectarNovoTest.DETAIL_409);
			assertThat(evo.chamadas("create")).isEmpty();
		}
		assertThat(jdbc.sql("SELECT count(*) FROM numero WHERE instancia = 'corrida-mista'").query(Integer.class).single()).isEqualTo(1);
		assertThat(estado.emCriacao("corrida-mista")).isFalse();
		assertThat(evo.chamadas("delete")).isEmpty();
	}
}
