package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAP.1 (spec P, D3) na P3: com a chave desligada (o padrão), as quatro rotas novas dão 404 antes da permissão e nada é gravado; a operação de hoje não muda. */
class PlanoEIdentidadeDesligadosTest extends BaseDoPainelDoCliente {

	@Test
	void cap1_com_a_chave_desligada_uso_e_identidade_dao_404_para_qualquer_usuario_e_nao_gravam() {
		String responsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("atendimento_exclusao", "editar"));
		String semNada = usuarioDoCliente(2, 295, "sem.perm", Map.of());
		String deA = usuarioDoCliente(1, USUARIO_DE_A, "ana.a", Map.of("atendimento_exclusao", "editar"));
		String png = ImagensDeTeste.base64(ImagensDeTeste.png(10, 10));
		for (String token : new String[]{responsavel, semNada, deA, tokenDoDonoDaEquipe()}) {
			assertThat(status(obterFora("/api/cliente/uso", token))).isEqualTo(404);
			assertThat(status(obterFora("/api/cliente/identidade", token))).isEqualTo(404);
			assertThat(status(obterFora("/api/cliente/identidade/logo", token))).isEqualTo(404);
			var put = pedirFora("PUT", "/api/cliente/identidade", token, "{\"nome_exibicao\":\"X\",\"logo_base64\":\"" + png + "\"}");
			assertThat(status(put)).isEqualTo(404);
			assertThat(texto(put)).isEqualTo("{\"detail\":\"Not Found\"}");
		}
		assertThat(comoSuperusuario("SELECT count(*) FROM painel_do_cliente")).isEqualTo("0");
	}

	@Test
	void cap1_com_a_chave_desligada_o_painel_nao_traz_nome_de_exibicao_nem_logo() {
		String responsavel = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("atendimento_exclusao", "editar"));
		var r = painelComo(responsavel);
		assertThat(corpo(r).get("modo").asString()).isEqualTo("operacao");
		assertThat(corpo(r).get("cliente").isNull()).isTrue();
	}
}
