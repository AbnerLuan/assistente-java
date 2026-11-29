package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.TesteDaEquipe;

/** Spec T2, CAT2.5: no PESSOAL a paleta da equipe não existe: as duas rotas dão o 404 de sempre, mesmo para o dono da equipe. */
class TemaDaEquipeNoPessoalTest extends TesteDaEquipe {

	@Test
	void cat2_5_as_rotas_dao_404_no_pessoal() {
		String token = tokenDoDonoDaEquipe();
		assertThat(status(pedirFora("GET", "/api/equipe/tema", token, null))).isEqualTo(404);
		assertThat(status(pedirFora("PUT", "/api/equipe/tema", token, "{\"tema\":\"otimiza\"}"))).isEqualTo(404);
	}
}
