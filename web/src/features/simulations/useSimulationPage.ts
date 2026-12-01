import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { getApiSimulationsOptions } from '@/api/generated/@tanstack/react-query.gen'
import { STATUS_FILTERS, type StatusFilter } from './status'

/** How many simulations the table shows at a time. */
export const PAGE_SIZE = 20

/**
 * One page of the simulations, as the server gives it. While another page is on its way the
 * previous one stays on screen, so the table does not jump.
 */
export function useSimulationPage(page: number, filter: StatusFilter) {
  return useQuery({
    ...getApiSimulationsOptions({
      query: { page, size: PAGE_SIZE, status: [...STATUS_FILTERS[filter].statuses] },
    }),
    placeholderData: keepPreviousData,
  })
}
