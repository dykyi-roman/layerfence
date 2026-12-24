<?php

declare(strict_types=1);

namespace App\Domain;

use App\Infrastructure\StockGateway;

/**
 * @property StockGateway $magic
 * @method StockGateway find(string $sku)
 */
final class Report
{
    /**
     * The gateway in use.
     *
     * @var StockGateway|null
     */
    private $gateway;

    /** @var list<StockGateway> */
    private array $all = [];

    /**
     * Sends the report.
     *
     * @param StockGateway $gateway
     * @return StockGateway[]
     */
    #[\ReturnTypeWillChange]
    public function send(
        $gateway,
    ) {
        /** @var StockGateway $local */
        $local = $this->gateway;

        return [$local];
    }

    public function reload(StockGateway $other): void
    {
        $this->gateway = new StockGateway();
    }
}
