package br.com.confirmia.assistente.contrato;

/** CA20.3 no perfil PESSOAL (o padrão do profile test). */
class ContratoDasRotasPessoalTest extends ContratoDasRotasBase {

	@Override
	String perfil() {
		return "pessoal";
	}
}
